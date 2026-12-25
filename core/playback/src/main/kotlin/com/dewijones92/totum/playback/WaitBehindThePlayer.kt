package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.PlayerSpot

/**
 * A download made from a stream stands still while the player reads the rest of that stream in one go (ADR 186), which
 * is most of a long item. This says so once when it starts and once when it is over, and keeps the progress true
 * meanwhile: every [LOOK_EVERY_MS], from what the cache holds, and only while nothing moves. It is behind the player
 * only while that plays: a paused one is not what fills the file.
 */
internal class WaitBehindThePlayer(
    private val length: Long,
    private val heldBytes: () -> Long,
    private val spot: () -> PlayerSpot?,
    private val progress: (heldBytes: Long, behindThePlayer: Boolean) -> Unit,
    private val log: (String) -> Unit,
) {
    private var waitedMs = 0L

    /** Nothing has moved for [forMs]. Called about once a second. */
    fun still(forMs: Long) {
        if (forMs < WORTH_SAYING_MS) return
        if (waitedMs == 0L) {
            log("its download waits, most likely for the player, which reads this stream too: ${whereThingsAre()}")
        }
        waitedMs = maxOf(waitedMs, forMs)
        if (forMs % LOOK_EVERY_MS == 0L) progress(heldBytes(), spot()?.playing == true)
    }

    /** The part that was waited for is in. */
    fun movedOn() {
        if (waitedMs == 0L) return
        log("its download goes on after a wait of about ${waitedMs / MS_PER_SECOND} s: ${whereThingsAre()}")
        waitedMs = 0L
    }

    private fun whereThingsAre(): String {
        val player = spot()?.let { now ->
            val end = now.durationMs?.let { "${it / MS_PER_SECOND} s" } ?: "an unknown length"
            "the player is at ${now.positionMs / MS_PER_SECOND} s of $end [playing=${now.playing}]"
        } ?: "no player has it now"
        return "${heldBytes()} of $length bytes are in the cache, $player"
    }

    internal companion object {
        const val WORTH_SAYING_MS = 3_000L
        const val LOOK_EVERY_MS = 5_000L
        private const val MS_PER_SECOND = 1_000L
    }
}
