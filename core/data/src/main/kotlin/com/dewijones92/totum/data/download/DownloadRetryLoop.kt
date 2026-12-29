package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.network.LinkHealth
import com.dewijones92.totum.data.network.LinkTrouble
import com.dewijones92.totum.data.network.NetworkHealth
import com.dewijones92.totum.domain.DownloadFailureCause
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.cause
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withTimeoutOrNull

internal sealed interface Attempt {
    data object Finished : Attempt

    data class Failed(
        val failure: DownloadState.Failed,
        val bytesKept: Long,
        val totalBytes: Long?,
        val bytesMoved: Long,
        val bytesReached: Long,
    ) : Attempt {
        val stoppedForItsNetwork: Boolean get() = WAITS_FOR_ITS_NETWORK in failure.reason

        val askedToSlowDown: Boolean get() = ASKED_TO_SLOW_DOWN.containsMatchIn(failure.reason)
    }
}

internal class DownloadRetryLoop(
    private val phases: DownloadPhases,
    private val connectivity: Connectivity,
    private val automaticMayUse: (Signal) -> Boolean,
    private val clockMs: () -> Long,
    private val health: NetworkHealth = NetworkHealth.ALWAYS_GOOD,
    private val emit: (DownloadEvent) -> Unit,
) {

    private val slots = AdjustableSlots(health.now().downloadsAtOnce())

    private val policy = RetryPolicy(clockMs = clockMs)

    fun adaptTo(link: LinkHealth) {
        val next = link.downloadsAtOnce()
        val before = slots.limit
        slots.limitTo(next)
        if (before != next) {
            Diag.log(
                "download",
                "dewidebug downloads at once $before -> $next: the link is ${link.quality} " +
                    "[running=${slots.running} metered=${link.metered}]; a running download is never stopped " +
                    "for this, only the next one waits",
            )
        }
    }

    suspend fun run(media: MediaItem, origin: DownloadOrigin, fetch: suspend () -> Attempt): Attempt.Failed? {
        val tally = AttemptTally()
        var kept = 0L
        var total: Long? = null
        var first = true
        while (true) {
            val waited = (!first || origin != DownloadOrigin.HAND) && awaitUsable(media, origin, kept)
            val resuming = waited || !first
            first = false
            val failed = withSlot(media, onStart = { if (resuming) announceLookup(media, kept, total) }) {
                fetch()
            } as? Attempt.Failed
            if (failed == null) {
                landed(media, tally)
                return null
            }
            kept = failed.bytesKept
            total = failed.totalBytes
            val linkFailed = failed.failure.cause == DownloadFailureCause.NETWORK && !failed.stoppedForItsNetwork
            if (linkFailed && connectivity.now().online) {
                health.noteTrouble(LinkTrouble.DOWNLOAD_NETWORK_FAILURE)
            }
            tally.after(failed)
            when (val next = policy.decide(failed.failure, canGoOnAfter(failed, origin), tally)) {
                is RetryDecision.PauseForSignal -> pausedForSignal(media, failed, tally, next)
                is RetryDecision.WaitThenRetry -> waitThenRetry(media, failed, tally, next)
                is RetryDecision.GiveUp -> {
                    gaveUp(media, failed, tally, next)
                    return failed
                }
            }
        }
    }

    fun rightNow(origin: DownloadOrigin): FetchRight {
        val signal = connectivity.now()
        return when {
            !signal.online -> FetchRight.NO_SIGNAL
            !origin.mayUse(signal, automaticMayUse) -> FetchRight.NOT_THIS_NETWORK
            else -> FetchRight.ALLOWED
        }
    }

    private fun canGoOnAfter(failed: Attempt.Failed, origin: DownloadOrigin): Boolean =
        !failed.stoppedForItsNetwork && rightNow(origin) == FetchRight.ALLOWED

    private fun landed(media: MediaItem, tally: AttemptTally) {
        if (tally.withNetwork + tally.other + tally.toldToWait + tally.pausedForSignal > 0) {
            Diag.log(
                "download",
                "dewidebug \"${media.title}\" landed after ${describe(tally)}",
            )
        }
    }

    private fun describe(tally: AttemptTally): String =
        "${tally.withNetwork} network-trouble retries and ${tally.other} other retries made with a connection, " +
            "${tally.toldToWait} waits YouTube asked for, " +
            "${tally.pausedForSignal} pauses with no signal (those do not count)"

    private fun announce(media: MediaItem, kept: Long, total: Long?, phase: DownloadPhase) {
        emit(DownloadEvent(media, DownloadState.Downloading(kept, total?.takeIf { it >= kept }, phase)))
    }

    private fun pausedForSignal(
        media: MediaItem,
        failed: Attempt.Failed,
        tally: AttemptTally,
        next: RetryDecision.PauseForSignal,
    ) {
        Diag.log(
            "download",
            "dewidebug \"${media.title}\" paused, not failed: there is no usable connection " +
                "(pause ${next.pauses}; cause=${failed.failure.cause}; holding ${failed.bytesKept}B of " +
                "${failed.totalBytes ?: "an unknown total"}; ${describe(tally)}; " +
                "reason ${failed.failure.reason.take(REASON_CHARS)})",
        )
        val phase = DownloadPhase.WaitingForSignal(clockMs(), failed.bytesKept)
        phases.set(media.id, phase)
        announce(media, failed.bytesKept, failed.totalBytes, phase)
    }

    private suspend fun waitThenRetry(
        media: MediaItem,
        failed: Attempt.Failed,
        tally: AttemptTally,
        next: RetryDecision.WaitThenRetry,
    ) {
        val atMs = clockMs() + next.delayMs
        Diag.log(
            "download",
            "dewidebug \"${media.title}\" will retry in ${next.delayMs / MS_PER_S}s " +
                "(try ${next.attempt} of ${next.of} before the long wait; cause=${failed.failure.cause}; " +
                "holding ${failed.bytesKept}B of ${failed.totalBytes ?: "an unknown total"}; " +
                "moved ${failed.bytesMoved}B in this attempt, which got to ${failed.bytesReached}B; " +
                "${describe(tally)}; " +
                "reason ${failed.failure.reason.take(REASON_CHARS)})",
        )
        val phase = DownloadPhase.RetryingIn(
            next.attempt,
            atMs,
            failed.bytesKept,
            failed.failure.reason,
            toldToWait = next.toldToWait,
        )
        phases.set(media.id, phase)
        phases.plan(media.id, RetryPlan(next.attempt, next.of, atMs), failed.failure.reason)
        announce(media, failed.bytesKept, failed.totalBytes, phase)
        delay(next.delayMs)
        phases.dropPlan(media.id)
    }

    private fun gaveUp(
        media: MediaItem,
        failed: Attempt.Failed,
        tally: AttemptTally,
        next: RetryDecision.GiveUp,
    ) {
        Diag.warn(
            "download",
            "dewidebug \"${media.title}\" failed for good: ${next.why} (cause=${failed.failure.cause}; " +
                "holding ${failed.bytesKept}B; ${describe(tally)}; reason ${failed.failure.reason.take(REASON_CHARS)})",
        )
    }

    private fun announceLookup(media: MediaItem, kept: Long, total: Long?) {
        Diag.log(
            "download",
            "dewidebug \"${media.title}\" is looking up its stream again after a pause; " +
                "announcing it so the download hold is taken again before any byte moves " +
                "(holding ${kept}B of ${total ?: "an unknown total"})",
        )
        announce(media, kept, total, DownloadPhase.LookingUp(clockMs()))
    }

    private suspend fun <T> withSlot(media: MediaItem, onStart: () -> Unit, block: suspend () -> T): T {
        val queued = slots.isFull
        if (queued) {
            val ahead = phases.enqueue(media.id)
            Diag.log(
                "download",
                "waiting for a free slot: ${media.title} ($ahead ahead of it; at most ${slots.limit} at once " +
                    "while the link is ${health.now().quality})",
            )
        }
        try {
            return slots.withSlot {
                phases.dequeue(media.id)
                phases.set(media.id, DownloadPhase.LookingUp(clockMs()))
                onStart()
                block()
            }
        } finally {
            phases.dequeue(media.id)
        }
    }

    private fun announceWaiting(
        media: MediaItem,
        phase: DownloadPhase,
        signal: Signal,
        origin: DownloadOrigin,
        kept: Long,
    ) {
        phases.set(media.id, phase)
        announce(media, kept, null, phase)
        val waitingFor = when {
            phase !is DownloadPhase.WaitingForWifi -> "signal"
            origin == DownloadOrigin.WIFI_ONLY ->
                "Wi-Fi (a copy from the Pi or a trip fetch keeps to Wi-Fi whatever the setting says)"
            else -> "Wi-Fi (automatic download, Wi-Fi only is on)"
        }
        Diag.log(
            "download",
            "dewidebug \"${media.title}\" is waiting for $waitingFor" +
                " [online=${signal.online} metered=${signal.metered} origin=$origin holding ${kept}B]",
        )
    }

    private suspend fun awaitUsable(media: MediaItem, origin: DownloadOrigin, kept: Long): Boolean {
        val since = clockMs()
        var announced: DownloadPhase? = null
        while (true) {
            val signal = connectivity.now()
            val phase = when {
                !signal.online -> DownloadPhase.WaitingForSignal(since, kept)
                !origin.mayUse(signal, automaticMayUse) -> DownloadPhase.WaitingForWifi(since, kept)
                else -> break
            }
            if (phase != announced) {
                announced = phase
                announceWaiting(media, phase, signal, origin, kept)
            }
            withTimeoutOrNull(RECHECK_MS) {
                connectivity.changes().firstOrNull { it != signal && it == connectivity.now() } ?: awaitCancellation()
            }
        }
        if (announced != null) {
            Diag.log(
                "download",
                "dewidebug \"${media.title}\" can go on: a usable connection is back after " +
                    "${(clockMs() - since) / MS_PER_S}s, " +
                    "resuming from ${kept}B",
            )
            delay(RESUME_SETTLE_MS)
        }
        return announced != null
    }
}

internal const val DOWNLOADS_AT_ONCE_GOOD = 4
internal const val DOWNLOADS_AT_ONCE_WEAK = 2
internal const val A_STEP_FORWARD_BYTES = 1024L * 1024

private fun LinkHealth.downloadsAtOnce(): Int = if (weak) DOWNLOADS_AT_ONCE_WEAK else DOWNLOADS_AT_ONCE_GOOD

private val ASKED_TO_SLOW_DOWN = Regex("""\b429\b""")
private const val RECHECK_MS = 30_000L
private const val RESUME_SETTLE_MS = 2_000L
private const val MS_PER_S = 1_000L
private const val REASON_CHARS = 120
