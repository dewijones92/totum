package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.diagnostics.DiagnosticsUploader.Companion.HAND_SENT_KIND
import com.dewijones92.totum.diagnostics.DiagnosticsUploader.Companion.MAX_STATE_ATTEMPTS
import kotlinx.coroutines.CancellationException
import java.io.File

internal class StateSource(
    private val dump: suspend (BuildFor) -> ByteArray?,
    private val cache: StateCache,
    private val build: SharedBuild<StateCache.Held?>,
    val limitBytes: Long,
    val unfinishedBuildFor: () -> List<String>,
    val wentWithoutState: (String) -> Unit,
) {
    var gatherFailure: Throwable? = null
        private set

    suspend fun held(gather: suspend () -> ByteArray?): StateCache.Held? = build.await { cache.bytes(gather) }

    suspend fun gather(who: BuildFor): ByteArray? {
        gatherFailure = null
        return runCatching { dump(who) }.getOrElse { error ->
            if (error is CancellationException) throw error
            gatherFailure = error
            Diag.warn("diagnostics", "state not sent: the dump could not be gathered", error)
            null
        }
    }
}

@Suppress("TooManyFunctions")
internal class OwedStates(
    private val pending: () -> List<File>,
    private val sink: ReportSink,
    private val source: StateSource,
    private val standing: ReportStanding,
    private val limits: DrainLimits,
    private val letReportsGoFirst: suspend (DrainPass) -> Unit,
) {
    suspend fun sendOwed(pass: DrainPass) {
        if (pass.attempted > 0 && pass.answered == 0) {
            Diag.log(
                "diagnostics",
                "${pass.trigger.label}: no report was answered (${pass.attempted} tried), so no state is built or " +
                    "sent this pass; states wait for a link that answers",
            )
            return
        }
        countUnfinishedBuild()
        val handled = mutableSetOf<String>()
        var silent = 0
        while (true) {
            letReportsGoFirst(pass)
            if (limits.outOfTime(pass, handled)) return
            val file = pending()
                .filter { it.name !in handled && ReportReceipt(it).read() != null }
                .maxWithOrNull(compareBy<File> { isAPersons(it) }.thenBy { it.name }) ?: return
            handled += file.name
            val outcome = settleState(file, pass)
            outcome.why?.let { pass.detailsWhy = it }
            if (outcome.settled) pass.settled++
            standing.refresh()
            if (outcome.why == WaitReason.LOW_MEMORY) return
            silent = if (outcome.noReply) silent + 1 else 0
            if (silent >= MAX_SILENT_STATES) {
                Diag.log(
                    "diagnostics",
                    "${pass.trigger.label}: $silent states in a row got no reply, so the rest wait for a better link",
                )
                return
            }
        }
    }

    private fun isAPersons(file: File): Boolean = reportKind(file) == HAND_SENT_KIND

    private fun builtFor(file: File, pass: DrainPass): BuildFor = when {
        pass.trigger == DrainTrigger.TAP -> BuildFor.A_TAP
        isAPersons(file) -> BuildFor.A_PERSONS_REPORT
        else -> BuildFor.THE_BACKGROUND
    }

    private class Settled(val settled: Boolean, val noReply: Boolean, val why: WaitReason? = null)

    private suspend fun settleState(file: File, pass: DrainPass): Settled {
        val receipt = ReportReceipt(file)
        val held = receipt.read() ?: return Settled(settled = false, noReply = false)
        val label = held.reportId ?: "no id"
        val attempt = held.stateAttempts + 1
        val waitedMs = limits.now() - file.lastModified()
        if (waitedMs > STATE_EXPIRES_AFTER_MS) {
            Diag.warn(
                "diagnostics",
                "state for report $label waited more than ${STATE_EXPIRES_AFTER_MS / MS_PER_DAY} days; giving up, " +
                    "the report stays without its state",
            )
            file.delete()
            receipt.delete()
            standing.ended(file.name, ReportEnd.SENT_WITHOUT_DETAILS)
            return Settled(settled = true, noReply = false)
        }
        Diag.log(
            "diagnostics",
            "report ${file.name} was accepted as $label; sending its state " +
                "(gathering it has failed ${held.stateAttempts} of $MAX_STATE_ATTEMPTS times)",
        )
        when (val verdict = tryState(file, held, pass)) {
            is StateVerdict.Sent -> {
                standing.ended(file.name, ReportEnd.SENT_WITH_DETAILS)
                Diag.log("diagnostics", "state ${verdict.bytes} bytes sent for report $label")
            }
            is StateVerdict.GiveUp -> {
                standing.ended(file.name, ReportEnd.SENT_WITHOUT_DETAILS)
                Diag.warn(
                    "diagnostics",
                    "state for report $label: ${verdict.why}; the report stays without its state",
                )
            }
            is StateVerdict.Retry -> return retryState(file, receipt, held, verdict, attempt)
        }
        file.delete()
        receipt.delete()
        return Settled(settled = true, noReply = false)
    }

    private fun retryState(
        file: File,
        receipt: ReportReceipt,
        held: Receipt,
        verdict: StateVerdict.Retry,
        attempt: Int,
    ): Settled {
        val label = held.reportId ?: "no id"
        if (!limits.hasNetwork()) {
            Diag.log(
                "diagnostics",
                "state for report $label failed (${verdict.why}); not counted against its $MAX_STATE_ATTEMPTS " +
                    "attempts, because the phone has no network; kept pending with its report",
            )
            return Settled(settled = false, noReply = verdict.noReply, why = WaitReason.NO_NETWORK)
        }
        if (!verdict.counts) {
            Diag.log(
                "diagnostics",
                "state for report $label failed (${verdict.why}); not counted against its $MAX_STATE_ATTEMPTS " +
                    "attempts, because only a failure to gather it counts; kept pending with its report; " +
                    "waiting because ${verdict.reason.logWords}",
            )
            return Settled(settled = false, noReply = verdict.noReply, why = verdict.reason)
        }
        if (attempt < MAX_STATE_ATTEMPTS) {
            runCatching { receipt.write(held.copy(stateAttempts = attempt)) }.onFailure { error ->
                Diag.warn("diagnostics", "the attempt count for report $label could not be kept", error)
            }
            Diag.log(
                "diagnostics",
                "state for report $label failed (${verdict.why}); kept pending with its report, " +
                    "attempt $attempt of $MAX_STATE_ATTEMPTS; waiting because ${verdict.reason.logWords}",
            )
            return Settled(settled = false, noReply = verdict.noReply, why = verdict.reason)
        }
        source.wentWithoutState(file.name)
        standing.ended(file.name, ReportEnd.SENT_WITHOUT_DETAILS)
        Diag.warn(
            "diagnostics",
            "giving up on the state for report $label after $attempt attempts (last: ${verdict.why}); " +
                "the report stays without its state",
        )
        file.delete()
        receipt.delete()
        return Settled(settled = true, noReply = false)
    }

    private suspend fun tryState(file: File, receipt: Receipt, pass: DrainPass): StateVerdict {
        val usedUp = receipt.stateAttempts >= MAX_STATE_ATTEMPTS
        val held = source.held { if (usedUp) null else source.gather(builtFor(file, pass)) }
            ?: return if (usedUp) noMoreBuilds(file) else notGathered()
        val bytes = held.bytes
        if (bytes.size > source.limitBytes) {
            return StateVerdict.GiveUp(
                "state too large, ${bytes.size} bytes against the limit of ${source.limitBytes} bytes, not sent",
            )
        }
        val age = StateAge.words(held.ageMs)
        Diag.log("diagnostics", "dewidebug report ${file.name}: $age (reused=${held.reused}, ageMs=${held.ageMs})")
        val reply = replyOr("state upload failed") {
            sink.postState(
                bytes,
                "state",
                receipt.reportId,
                key = file.name + STATE_KEY_SUFFIX,
                age = age,
                savedAs = PartSentLog.STATE,
                trip = limits.trip(pass) { letReportsGoFirst(pass) },
            )
        }
        return when {
            reply.accepted -> StateVerdict.Sent(bytes.size)
            reply.retryable -> StateVerdict.Retry(
                reply.code?.let { "HTTP $it" } ?: "no reply",
                noReply = reply.code == null && !reply.moved,
                limits.waitReasonFor(reply),
                counts = false,
            )
            else -> StateVerdict.GiveUp(
                "refused with HTTP ${reply.code}${if (reply.code == HTTP_TOO_LARGE) " (state too large)" else ""}, " +
                    "not retried",
            )
        }
    }

    suspend fun sendNow(): StateSend {
        val bytes = source.gather(BuildFor.A_TAP) ?: return when (source.gatherFailure) {
            is MemoryIsLow -> refused(StateSend.LowMemory, "the phone is low on memory")
            else -> refused(StateSend.NotGathered, "nothing was gathered")
        }
        if (bytes.size > source.limitBytes) {
            return refused(
                StateSend.Refused,
                "state too large, ${bytes.size} bytes against the limit of ${source.limitBytes} bytes, not sent",
            )
        }
        val startedMs = limits.now()
        val reply = replyOr("state upload failed") {
            val trip = Trip(leftMs = { limits.leftMs(startedMs) }, online = limits.hasNetwork)
            sink.postState(bytes, "state", null, trip = trip)
        }
        Diag.log("diagnostics", "state ${bytes.size} bytes gzipped, sent=${reply.accepted} http=${reply.code}")
        return if (reply.accepted) StateSend.Sent(bytes.size) else StateSend.Refused
    }

    private fun noMoreBuilds(file: File): StateVerdict {
        source.wentWithoutState(file.name)
        return StateVerdict.GiveUp("its $MAX_STATE_ATTEMPTS attempts to gather it are used up")
    }

    private fun notGathered(): StateVerdict {
        val reason = when (source.gatherFailure) {
            is OutOfMemoryError -> WaitReason.OUT_OF_MEMORY
            is MemoryIsLow -> WaitReason.LOW_MEMORY
            else -> WaitReason.STATE_NOT_GATHERED
        }
        val counts = reason != WaitReason.LOW_MEMORY
        return StateVerdict.Retry("the dump could not be gathered", noReply = false, reason, counts)
    }

    /** The app did not live through the last build, so each report it was for has fewer attempts left. */
    private fun countUnfinishedBuild() {
        val reports = source.unfinishedBuildFor().toSet()
        pending().filter { it.name in reports }.forEach { file ->
            val receipt = ReportReceipt(file)
            val held = receipt.read() ?: return@forEach
            val attempts = held.stateAttempts + UNFINISHED_COSTS
            runCatching { receipt.write(held.copy(stateAttempts = attempts)) }
                .warnOnFailure("the unfinished state build for ${file.name} could not be counted")
            Diag.warn(
                "diagnostics",
                "dewidebug the app ended while the state for ${file.name} was being built; that counts as " +
                    "$UNFINISHED_COSTS of its $MAX_STATE_ATTEMPTS attempts, $attempts now used",
            )
        }
    }

    private sealed interface StateVerdict {
        data class Sent(val bytes: Int) : StateVerdict
        data class Retry(val why: String, val noReply: Boolean, val reason: WaitReason, val counts: Boolean) :
            StateVerdict
        data class GiveUp(val why: String) : StateVerdict
    }

    fun refused(result: StateSend, why: String): StateSend {
        Diag.log("diagnostics", "state not sent: $why")
        return result
    }

    private companion object {
        /** Two builds that the app did not live through use up all the attempts. */
        const val UNFINISHED_COSTS = 3
        const val MAX_SILENT_STATES = 2
        const val STATE_EXPIRES_AFTER_MS = 7L * 24 * 60 * 60 * 1000
        const val MS_PER_DAY = 24L * 60 * 60 * 1000
        const val HTTP_TOO_LARGE = 413
        const val STATE_KEY_SUFFIX = ".state"
    }
}
