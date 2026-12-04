package com.dewijones92.totum.diagnostics

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.common.Diag
import com.google.common.util.concurrent.ListenableFuture
import java.time.Duration
import java.util.concurrent.TimeUnit

public enum class DrainVerdict { DONE, RETRY }

internal object BackgroundDrain {
    fun verdictOf(report: DrainReport): DrainVerdict =
        if (report.suppressed || report.outcome.kept == 0) DrainVerdict.DONE else DrainVerdict.RETRY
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

internal class NetworkReturnNudge(
    private val waiting: () -> WaitingReports,
    private val now: () -> Long,
    private val drain: () -> Unit,
    private val minGapMs: Long = DEFAULT_MIN_GAP_MS,
) {
    private var wasOnline: Boolean? = null
    private var lastDrainAtMs: Long? = null

    fun onOnline(online: Boolean) {
        val before = wasOnline
        wasOnline = online
        if (before == null) {
            Diag.log(
                "diagnostics",
                "network watch started, online=$online; only a change from offline to online drains"
            )
            return
        }
        if (before || !online) return
        val held = waiting()
        if (!held.any || !held.willSendByItself) {
            Diag.log(
                "diagnostics",
                "network came back; nothing to send (${held.reports} report(s), ${held.statesOnly} state(s) waiting, " +
                    "sending by itself=${held.willSendByItself})",
            )
            return
        }
        val last = lastDrainAtMs
        if (last != null && now() - last < minGapMs) {
            Diag.log(
                "diagnostics",
                "network came back again within ${minGapMs / MS_PER_SECOND} s of the last drain; not draining again"
            )
            return
        }
        lastDrainAtMs = now()
        Diag.log(
            "diagnostics",
            "network came back with ${held.reports} report(s) and ${held.statesOnly} state(s) waiting " +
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
        val verdict = container.homeReports.drainInBackground()
        Diag.log(
            "diagnostics",
            "background drain finished: $verdict" +
                if (verdict == DrainVerdict.RETRY) ", backs off and tries again" else "",
        )
        return if (verdict == DrainVerdict.DONE) Result.success() else Result.retry()
    }

    internal companion object {
        const val UNIQUE_NAME = "report-drain"
        const val REASON = "reason"
    }
}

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
        val request = OneTimeWorkRequestBuilder<ReportDrainWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, BACKOFF_FROM.toMillis(), TimeUnit.MILLISECONDS)
            .setInitialDelay(delayMs, TimeUnit.MILLISECONDS)
            .setInputData(Data.Builder().putString(ReportDrainWorker.REASON, reason).build())
            .build()
        val policy = if (existing == ExistingDrain.WAITING) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP
        val operation = runCatching { manager.enqueueUniqueWork(ReportDrainWorker.UNIQUE_NAME, policy, request) }
            .onFailure { Diag.warn("diagnostics", "background drain could not be queued ($reason)", it) }
            .getOrNull()
        Diag.log(
            "diagnostics",
            "background drain queued ($reason): runs when there is any network, after at least " +
                "${delayMs / MS_PER_SECOND} s, backing off from ${BACKOFF_FROM.seconds} s if it cannot finish " +
                "[existing=$existing policy=$policy]",
        )
        return operation
    }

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
        val BACKOFF_FROM: Duration = Duration.ofSeconds(30)
        const val SETTLE_LOOKUP_MS = 1_000L
        const val SETTLE_ENQUEUE_MS = 1_000L
        const val MS_PER_SECOND = 1000L
    }
}
