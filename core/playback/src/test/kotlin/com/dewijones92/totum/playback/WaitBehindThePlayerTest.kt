package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.PlayerSpot
import org.junit.Assert.assertEquals
import org.junit.Test

class WaitBehindThePlayerTest {

    private var held = 5_000L
    private var spot: PlayerSpot? = PlayerSpot(positionMs = 62_000, durationMs = 3_600_000, playing = true)
    private val told = mutableListOf<Long>()
    private val behind = mutableListOf<Boolean>()
    private val lines = mutableListOf<String>()
    private val waiting = WaitBehindThePlayer(58_000, { held }, { spot }, ::progress, lines::add)

    private fun progress(heldBytes: Long, behindThePlayer: Boolean) {
        told += heldBytes
        behind += behindThePlayer
    }

    private fun stillFor(seconds: Int) = (1..seconds).forEach { waiting.still(it * 1_000L) }

    @Test
    fun `a long wait follows the cache every five seconds and is logged once at each end`() {
        stillFor(7)
        held = 20_000
        stillFor(12)
        spot = spot?.copy(positionMs = 74_000)
        waiting.movedOn()

        assertEquals(listOf(5_000L, 20_000L, 20_000L), told)
        assertEquals(
            listOf(
                "its download waits, most likely for the player, which reads this stream too: " +
                    "5000 of 58000 bytes are in the cache, the player is at 62 s of 3600 s [playing=true]",
                "its download goes on after a wait of about 12 s: 20000 of 58000 bytes are in the cache, " +
                    "the player is at 74 s of 3600 s [playing=true]",
            ),
            lines,
        )
    }

    @Test
    fun `a part that comes within two seconds is no wait`() {
        stillFor(2)
        waiting.movedOn()

        assertEquals(emptyList<Long>(), told)
        assertEquals(emptyList<String>(), lines)
    }

    @Test
    fun `it is behind the player only while that plays`() {
        stillFor(5)
        spot = spot?.copy(playing = false)
        (6..10).forEach { waiting.still(it * 1_000L) }
        spot = null
        (11..15).forEach { waiting.still(it * 1_000L) }

        assertEquals(listOf(true, false, false), behind)
    }

    @Test
    fun `each wait is told on its own`() {
        repeat(2) {
            stillFor(4)
            waiting.movedOn()
        }

        assertEquals(4, lines.size)
    }

    @Test
    fun `with no player, or an item of unknown length, the line says so`() {
        spot = null
        stillFor(3)
        spot = PlayerSpot(positionMs = 1_000, durationMs = null, playing = false)
        waiting.movedOn()

        assertEquals("no player has it now", lines.first().substringAfter("in the cache, "))
        assertEquals(
            "the player is at 1 s of an unknown length [playing=false]",
            lines.last().substringAfter("in the cache, "),
        )
    }
}
