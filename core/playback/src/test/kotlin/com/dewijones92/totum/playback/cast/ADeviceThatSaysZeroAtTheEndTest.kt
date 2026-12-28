package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import com.dewijones92.totum.playback.cast.control.CastReading
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** As Kodi closes a film at its end it says "playing" at place 0 for about half a second, without a length. */
class ADeviceThatSaysZeroAtTheEndTest {

    private class Tv {
        private var clockMs = 1_000L
        val control = FakeCastControl(now = { clockMs })
        val player = bridge(now = { clockMs }).also {
            it.attach(control)
            it.playsFromTheApp("film")
        }

        /** One second later the device gives this answer. What the phone shows then. */
        fun says(placeMs: Long, lengthMs: Long? = LENGTH_MS, playing: Boolean = true): Long {
            clockMs += 1_000L
            control.currentReading = CastReading(placeMs, lengthMs, playing, atMs = clockMs)
            player.pollOnce()
            return player.positionNow()
        }

        val state: Int get() = player.snapshot().playbackState
    }

    private fun tvAt(placeMs: Long, lengthMs: Long? = LENGTH_MS) = Tv().apply {
        says(placeMs - 5_000L, lengthMs)
        says(placeMs, lengthMs)
    }

    @Test
    fun `letting go in that moment keeps the place it had reached`() {
        val tv = tvAt(62_000L)
        tv.says(placeMs = 0L, lengthMs = null)

        tv.player.detach()

        assertEquals(LENGTH_MS, tv.player.positionNow())
    }

    @Test
    fun `an end told right after it is an end, so the queue goes on`() {
        val tv = tvAt(62_000L)
        tv.says(placeMs = 0L, lengthMs = null)

        tv.control.onEnded(false)

        assertEquals(Player.STATE_ENDED, tv.state)
    }

    @Test
    fun `in that moment the phone shows the end and the length, also when the device says that it stands still`() {
        listOf(true, false).forEach { playing ->
            val tv = tvAt(62_000L)

            assertEquals("playing=$playing", LENGTH_MS, tv.says(placeMs = 0L, lengthMs = null, playing = playing))
            if (playing) assertEquals(LENGTH_MS, tv.player.snapshot().durationMs)
        }
    }

    @Test
    fun `a jump to the start made in Totum counts at once, also near the end`() {
        val tv = tvAt(62_000L)

        tv.player.seek(mediaItemIndex = 0, positionMs = 0L)

        assertEquals(0L, tv.player.positionNow())
        assertEquals(listOf(0L, 1_000L), listOf(tv.says(0L), tv.says(1_000L)))
    }

    @Test
    fun `a jump to the start made on the device counts at once earlier in the item`() {
        assertEquals(0L, tvAt(30_000L).says(0L))
    }

    @Test
    fun `an item started again on the device near its end is believed as soon as it has moved on`() {
        val tv = tvAt(60_000L)

        assertEquals(listOf(61_000L, 1_000L, 2_000L), listOf(0L, 1_000L, 2_000L).map { tv.says(it) })
    }

    @Test
    fun `the same item sent again after its end begins at the start at once`() {
        val sentAgain = listOf<(CastControlBridge<FakeItem>) -> Unit>(
            { it.playsFromTheApp("film") },
            {
                it.seek(mediaItemIndex = 0, positionMs = 0L)
                it.prepare()
            },
        )
        sentAgain.forEachIndexed { way, again ->
            val tv = tvAt(62_000L)
            tv.says(placeMs = 0L, lengthMs = null)
            tv.control.onEnded(false)

            again(tv.player)

            assertTrue("way $way: ${tv.control.calls}", tv.control.loads.size == 2)
            assertEquals("way $way", listOf(0L, 1_000L), listOf(tv.says(0L), tv.says(1_000L)))
            assertEquals("way $way", Player.STATE_READY, tv.state)
        }
    }

    @Test
    fun `a device that stays at 0 is believed after three such answers`() {
        val tv = tvAt(62_000L)

        assertEquals(listOf(LENGTH_MS, LENGTH_MS, LENGTH_MS, 0L, 0L), List(5) { tv.says(0L) })
    }

    @Test
    fun `without a known length the device is believed`() {
        assertEquals(0L, tvAt(62_000L, lengthMs = null).says(0L, lengthMs = null))
    }

    private companion object {
        const val LENGTH_MS = 63_000L
    }
}
