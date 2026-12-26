package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.TargetStartTimes

internal class DeckStartTimes(
    private val label: String,
    private val clock: () -> Long,
    private val onHeard: () -> Unit = {},
) {
    private var reachedInMs = 0L
    private var reachedSinkWaitMs = 0L
    private var linkMs = 0L
    private var sinkWaitMs = 0L
    private var queuedMs = 0L
    private var beganAtMs = 0L
    private var resolveMs = 0L
    private var resolveWaitedMs = 0L
    private var loadMs = 0L
    private var fromMs = 0L
    private var again = false
    private var last: TargetStartTimes? = null

    @Synchronized
    fun linked(tookMs: Long, sinkWaitMs: Long) {
        reachedInMs = tookMs
        reachedSinkWaitMs = sinkWaitMs
    }

    @Synchronized
    fun begin(acceptedAtMs: Long?) {
        beganAtMs = clock()
        linkMs = reachedInMs
        sinkWaitMs = reachedSinkWaitMs
        reachedInMs = 0
        reachedSinkWaitMs = 0
        queuedMs = acceptedAtMs?.let { (beganAtMs - it - linkMs).coerceAtLeast(0) } ?: 0
        resolveMs = 0
        resolveWaitedMs = 0
        loadMs = 0
    }

    @Synchronized
    fun lookedUp(tookMs: Long, waitedMs: Long) {
        resolveMs += tookMs
        resolveWaitedMs += waitedMs
    }

    @Synchronized
    fun loaded(itemId: String, fromMs: Long, tookMs: Long) {
        loadMs += tookMs
        this.fromMs = fromMs
        again = false
        last = TargetStartTimes(
            itemId = itemId,
            sentAtMs = clock(),
            queuedMs = queuedMs,
            linkMs = linkMs,
            sinkWaitMs = sinkWaitMs,
            resolveMs = resolveMs,
            resolveWaitedMs = resolveWaitedMs,
            loadMs = loadMs,
            totalMs = totalMs(),
        )
    }

    /** The same item goes out once more. How long its start took stays, and it is told again when it plays. */
    @Synchronized
    fun loadedAgain(fromMs: Long) {
        this.fromMs = fromMs
        again = true
    }

    @Synchronized
    fun placeRead(itemId: String, placeMs: Long) {
        if (placeMs > fromMs) heard(itemId, "its place reached ${placeMs}ms, from ${fromMs}ms")
    }

    @Synchronized
    fun saysItPlays(itemId: String) = heard(itemId, "the device said it plays")

    private fun heard(itemId: String, how: String) {
        val sent = last?.takeIf { it.itemId == itemId && (it.firstPlaceMs == null || again) } ?: return
        if (sent.firstPlaceMs == null) {
            val known = sent.copy(firstPlaceMs = clock() - sent.sentAtMs)
            last = known
            Diag.log("targets", "$label: $itemId ${known.inWords()} [$how]")
        } else {
            Diag.log("targets", "dewidebug $label: $itemId plays again after it was sent another way [$how]")
        }
        again = false
        onHeard()
    }

    @Synchronized
    fun end() {
        if (last?.firstPlaceMs == null) last = null
    }

    @Synchronized
    fun state(): TargetStartTimes? =
        last?.takeIf { it.firstPlaceMs != null || clock() - it.sentAtMs >= UNHEARD_AFTER_MS }

    @Synchronized
    fun line(): String {
        val overlap = resolveMs - resolveWaitedMs
        return "accepted=${queuedMs}ms-before-the-link link=${linkMs}ms sinkWait=${sinkWaitMs}ms " +
            "resolve=${resolveMs}ms resolveWaitedAfterLink=${resolveWaitedMs}ms play=${loadMs}ms " +
            "total=${clock() - beganAtMs + linkMs}ms " +
            "(resolve ${if (overlap > 0) "overlapped the link by ${overlap}ms" else "did not overlap the link"})"
    }

    private fun totalMs(): Long = queuedMs + linkMs + clock() - beganAtMs

    private companion object {
        const val UNHEARD_AFTER_MS = 60_000L
    }
}
