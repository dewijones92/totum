package com.dewijones92.totum.playback.cast

/**
 * Asks an encoder for a key frame where a piece begins. To ask is only a wish: an encoder can give the key frame to an
 * earlier picture that is still inside, or to none. So it empties first, and what comes out is looked at.
 */
internal class KeyFramesInPlace(
    /** The next piece begins at the first key frame from here on, by what came out so far. */
    private val nextKeyUs: () -> Long,
    private val drain: () -> Int,
    private val ask: () -> Unit,
    private val nanoTime: () -> Long = System::nanoTime,
    private val pause: () -> Unit = { Thread.sleep(1) },
) {
    private var inside = 0

    /** So many never come out before the next one goes in. */
    private var keptBack = 0
    private var askedForPiece = Long.MIN_VALUE
    private var askedAtUs: Long? = null
    private var wasMissed = false
    private var asked = 0
    private var missed = 0
    private var stoodStill = 0
    private var waitedNs = 0L

    val waitedMs: Long get() = waitedNs / NANOS_PER_MILLI

    /**
     * Before the picture at [atUs] goes in. Which piece begins depends on what goes in: where a picture stands still, a
     * whole piece can go in before anything is out.
     */
    fun before(atUs: Long) {
        drain()
        if (!isDue(atUs)) return
        letAllOut()
        if (!isDue(atUs)) return
        ask()
        asked++
        askedForPiece = atUs / PIECE_US
        askedAtUs = atUs
        wasMissed = false
    }

    private fun isDue(atUs: Long) = atUs >= nextKeyUs() && (atUs / PIECE_US > askedForPiece || wasMissed)

    private fun letAllOut() {
        val began = nanoTime()
        var cameOutAt = began
        while (inside > keptBack) {
            if (drain() > 0) {
                cameOutAt = nanoTime()
            } else if (nanoTime() - cameOutAt < STANDS_STILL_NS) {
                pause()
            } else {
                keptBack = inside
                stoodStill++
            }
        }
        waitedNs += nanoTime() - began
    }

    fun wentIn() {
        inside++
    }

    fun cameOut(atUs: Long, isKey: Boolean) {
        inside--
        keptBack = minOf(keptBack, inside)
        if (isKey) wasMissed = false
        if (atUs < (askedAtUs ?: return)) return
        askedAtUs = null
        wasMissed = !isKey
        if (wasMissed) missed++
    }

    override fun toString(): String = "$asked key frames asked for, $missed did not come where they were asked for, " +
        "waited ${waitedMs}ms, stood still $stoodStill times, keeps $keptBack back"

    companion object {
        const val PIECE_S = 4
        private const val PIECE_US = PIECE_S * 1_000_000L
        private const val NANOS_PER_MILLI = 1_000_000L
        private const val STANDS_STILL_NS = 500 * NANOS_PER_MILLI
    }
}
