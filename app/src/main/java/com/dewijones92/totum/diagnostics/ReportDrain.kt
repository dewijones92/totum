package com.dewijones92.totum.diagnostics

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.network.LinkQuality
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

/** [RETRY_AFRESH] is a pass that left something but got bytes across, so the link is worth trying soon. */
public enum class DrainVerdict { DONE, RETRY, RETRY_AFRESH }

/** The next background pass: how long after this one, and how many passes in a row got nothing across by then. */
internal data class NextDrain(val delayMs: Long, val quietPasses: Int)

internal object BackgroundDrain {
    const val FIRST_WAIT_MS = 30_000L
    const val LONGEST_WAIT_MS = 15L * 60 * 1000

    fun verdictOf(report: DrainReport): DrainVerdict = when {
        report.suppressed || report.outcome.kept == 0 -> DrainVerdict.DONE
        report.progressed -> DrainVerdict.RETRY_AFRESH
        else -> DrainVerdict.RETRY
    }

    /** Doubles from [FIRST_WAIT_MS] and stops growing at [LONGEST_WAIT_MS]; WorkManager's own grows to five hours. */
    fun next(verdict: DrainVerdict, quietPasses: Int): NextDrain? = when (verdict) {
        DrainVerdict.DONE -> null
        DrainVerdict.RETRY_AFRESH -> NextDrain(FIRST_WAIT_MS, quietPasses = 1)
        DrainVerdict.RETRY -> NextDrain(waitAfter(quietPasses), quietPasses + 1)
    }

    private fun waitAfter(quietPasses: Int): Long =
        generateSequence(FIRST_WAIT_MS) { it * 2 }
            .takeWhile { it < LONGEST_WAIT_MS }
            .elementAtOrNull(quietPasses.coerceAtLeast(0)) ?: LONGEST_WAIT_MS
}

internal enum class ExistingDrain {
    NONE,
    WAITING,
    RUNNING,
    ;

    companion object {
        fun of(states: List<WorkInfo.State>): ExistingDrain = when {
            WorkInfo.State.RUNNING in states -> RUNNING
            states.any { it == WorkInfo.State.ENQUEUED || it == WorkInfo.State.BLOCKED } -> WAITING
            else -> NONE
        }
    }
}

internal enum class RetryDecision {
    Enqueue,
    Skip,
    ;

    companion object {
        fun of(existing: ExistingDrain, replaceWaiting: Boolean): RetryDecision = when (existing) {
            ExistingDrain.NONE -> Enqueue
            ExistingDrain.RUNNING -> Skip
            ExistingDrain.WAITING -> if (replaceWaiting) Enqueue else Skip
        }
    }
}

/** Drains when the link gets better: from nothing to anything, or from weak to good. */
internal class NetworkReturnNudge(
    private val waiting: () -> WaitingReports,
    private val now: () -> Long,
    private val drain: () -> Unit,
    private val minGapMs: Long = DEFAULT_MIN_GAP_MS,
) {
    private var before: LinkQuality? = null
    private var lastDrainAtMs: Long? = null

    fun onLink(quality: LinkQuality) {
        val was = before
        before = quality
        if (was == null) {
            Diag.log(
                "diagnostics",
                "network watch started, link=$quality; only a link that gets better drains",
            )
            return
        }
        val better = (was == LinkQuality.NONE && quality != LinkQuality.NONE) ||
            (was == LinkQuality.WEAK && quality == LinkQuality.GOOD)
        if (!better) return
        val change = "network went from $was to $quality"
        val held = waiting()
        if (!held.any || !held.willSendByItself) {
            Diag.log(
                "diagnostics",
                "$change; nothing to send (${held.reports} report(s), ${held.statesOnly} state(s) waiting, " +
                    "sending by itself=${held.willSendByItself})",
            )
            return
        }
        val last = lastDrainAtMs
        if (last != null && now() - last < minGapMs) {
            Diag.log(
                "diagnostics",
                "$change within ${minGapMs / MS_PER_SECOND} s of the last drain; not draining again",
            )
            return
        }
        lastDrainAtMs = now()
        Diag.log(
            "diagnostics",
            "$change with ${held.reports} report(s) and ${held.statesOnly} state(s) waiting " +
                "(${held.kb} KB); draining",
        )
        drain()
    }

    private companion object {
        const val DEFAULT_MIN_GAP_MS = 20_000L
        const val MS_PER_SECOND = 1000L
    }
}

public class ReportDrainWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as TotumApplication).container
        val reason = inputData.getString(REASON) ?: "no reason given"
        Diag.log(
            "diagnostics",
            "background drain starting (attempt ${runAttemptCount + 1}), queued because: $reason",
        )
        val quietPasses = inputData.getInt(QUIET_PASSES, 0)
        val verdict = container.homeReports.drainInBackground()
        val next = BackgroundDrain.next(verdict, quietPasses)
        Diag.log(
            "diagnostics",
            "background drain finished: $verdict after $quietPasses pass(es) in a row that got nothing across" +
                (next?.let { ", again in ${it.delayMs / MS_PER_SECOND} s" } ?: ""),
        )
        if (next == null) return Result.success()
        val queued = withContext(Dispatchers.IO) { WorkManagerReportRetry(applicationContext).queueAfterThisOne(next) }
        return if (queued) Result.success() else Result.retry()
    }

    internal companion object {
        const val UNIQUE_NAME = "report-drain"
        const val REASON = "reason"
        const val QUIET_PASSES = "quietPasses"
        private const val MS_PER_SECOND = 1000L
    }
}

/**
 * One background pass. The waits between passes are [BackgroundDrain]'s, but a pass that WorkManager stops, as it
 * does when the network goes, never gets to queue the next one. WorkManager then uses the back-off set here, counted
 * from when this work was queued: linear, because an exponential one is hours long after a journey full of drops.
 */
internal fun drainRequest(reason: String, delayMs: Long, quietPasses: Int): OneTimeWorkRequest =
    OneTimeWorkRequestBuilder<ReportDrainWorker>()
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .setBackoffCriteria(BackoffPolicy.LINEAR, BackgroundDrain.FIRST_WAIT_MS, TimeUnit.MILLISECONDS)
        .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
        .setInputData(
            Data.Builder()
                .putString(ReportDrainWorker.REASON, reason)
                .putInt(ReportDrainWorker.QUIET_PASSES, quietPasses)
                .build(),
        )
        .build()

internal class WorkManagerReportRetry(private val context: Context) : ReportRetryScheduler {
    override fun schedule(reason: String, delayMs: Long, replaceWaiting: Boolean, settleBeforeReturning: Boolean) {
        val manager = WorkManager.getInstance(context)
        val lookup = manager.getWorkInfosForUniqueWork(ReportDrainWorker.UNIQUE_NAME)
        if (settleBeforeReturning) {
            val existing = existingDrain(lookup, SETTLE_LOOKUP_MS)
            val operation = enqueue(manager, existing, reason, delayMs, replaceWaiting)
            settle(operation, reason)
            return
        }
        lookup.addListener(
            { enqueue(manager, existingDrain(lookup, waitMs = 0), reason, delayMs, replaceWaiting) },
            Runnable::run,
        )
    }

    private fun enqueue(
        manager: WorkManager,
        existing: ExistingDrain,
        reason: String,
        delayMs: Long,
        replaceWaiting: Boolean,
    ): Operation? {
        val decision = RetryDecision.of(existing, replaceWaiting)
        if (decision == RetryDecision.Skip) {
            Diag.log(
                "diagnostics",
                "background drain not queued again ($reason): one is already $existing, " +
                    "and replacing it would not help",
            )
            return null
        }
        val request = drainRequest(reason, delayMs, quietPasses = 0)
        val policy = if (existing == ExistingDrain.WAITING) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        val operation = runCatching { manager.enqueueUniqueWork(ReportDrainWorker.UNIQUE_NAME, policy, request) }
            .onFailure { Diag.warn("diagnostics", "background drain could not be queued ($reason)", it) }
            .getOrNull()
        Diag.log(
            "diagnostics",
            "background drain queued ($reason): runs when there is any network, after at least " +
                "${delayMs / MS_PER_SECOND} s, then again and again, at most " +
                "${BackgroundDrain.LONGEST_WAIT_MS / MS_PER_SECOND} s apart, while it cannot finish " +
                "[existing=$existing policy=$policy]",
        )
        return operation
    }

    /**
     * Queues the pass after the one that is running, from inside it. APPEND, because KEEP would drop it (this pass
     * still holds the unique name) and REPLACE would cancel the worker that is asking. The delay is ours, so it
     * stops growing at [BackgroundDrain.LONGEST_WAIT_MS], which `Result.retry()` would not.
     */
    fun queueAfterThisOne(next: NextDrain): Boolean = runCatching {
        WorkManager.getInstance(context)
            .enqueueUniqueWork(
                ReportDrainWorker.UNIQUE_NAME,
                ExistingWorkPolicy.APPEND_OR_REPLACE,
                drainRequest("the last pass left something", next.delayMs, next.quietPasses),
            )
            .result.get(SETTLE_ENQUEUE_MS, TimeUnit.MILLISECONDS)
    }.onFailure {
        Diag.warn("diagnostics", "the next background drain could not be queued; WorkManager's back-off is used", it)
    }.isSuccess

    private fun settle(operation: Operation?, reason: String) {
        if (operation == null) return
        runCatching { operation.result.get(SETTLE_ENQUEUE_MS, TimeUnit.MILLISECONDS) }
            .onSuccess { Diag.log("diagnostics", "background drain ($reason) is stored; the process may go now") }
            .onFailure { Diag.warn("diagnostics", "background drain ($reason) was not confirmed stored in time", it) }
    }

    private fun existingDrain(
        lookup: ListenableFuture<List<WorkInfo>>,
        waitMs: Long,
    ): ExistingDrain = runCatching {
        ExistingDrain.of(lookup.get(waitMs, TimeUnit.MILLISECONDS).map { it.state })
    }.getOrElse { error ->
        Diag.warn(
            "diagnostics",
            "could not ask whether a background drain is already queued; treating it as none",
            error
        )
        ExistingDrain.NONE
    }

    private companion object {
        const val SETTLE_LOOKUP_MS = 1_000L
        const val SETTLE_ENQUEUE_MS = 1_000L
        const val MS_PER_SECOND = 1000L
    }
}
