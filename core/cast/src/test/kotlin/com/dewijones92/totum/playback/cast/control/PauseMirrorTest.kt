package com.dewijones92.totum.playback.cast.control

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PauseMirrorTest {

    private var now = 100_000L
    private val mirror = PauseMirror({ now })

    private fun playing() {
        mirror.loaded()
        now += 10_000
        mirror.judge(devicePlays = true, believedPlaying = true)
    }

    @Test
    fun `a device paused by its own remote is followed, and so is its resume`() {
        playing()

        assertEquals(PauseVerdict.Follow(false), mirror.judge(devicePlays = false, believedPlaying = true))
        assertEquals(PauseVerdict.Follow(true), mirror.judge(devicePlays = true, believedPlaying = false))
    }

    @Test
    fun `a device that is buffering or cannot say changes nothing`() {
        playing()

        assertEquals(PauseVerdict.Agrees, mirror.judge(devicePlays = null, believedPlaying = true))
        assertEquals(PauseVerdict.Agrees, mirror.judge(devicePlays = null, believedPlaying = false))
    }

    @Test
    fun `just after Totum asked for something, the old answer waits, and is believed once it has settled`() {
        playing()
        mirror.asked()
        now += 1_000

        assertTrue(mirror.judge(devicePlays = false, believedPlaying = true) is PauseVerdict.Wait)
        now += PauseMirror.SETTLE_MS
        assertEquals(PauseVerdict.Follow(false), mirror.judge(devicePlays = false, believedPlaying = true))
    }

    @Test
    fun `a device that reads paused while it gets ready is not a pause until it has played`() {
        playing()
        mirror.loaded()
        now += 15_000

        assertTrue(mirror.judge(devicePlays = false, believedPlaying = true) is PauseVerdict.Wait)
        mirror.told(true)
        assertEquals(PauseVerdict.Follow(false), mirror.judge(devicePlays = false, believedPlaying = true))
    }

    @Test
    fun `a reading tells playing, paused and neither apart, and keeps it when only the place moves`() {
        val paused = CastReading(1_000, 60_000, playing = false, atMs = 5, paused = true)
        val buffering = CastReading(1_000, 60_000, playing = false, atMs = 5)

        assertEquals(true, CastReading(1_000, 60_000, playing = true, atMs = 5).playsNow)
        assertEquals(false, paused.playsNow)
        assertNull(buffering.playsNow)
        assertEquals(false, paused.movedTo(9_000, 6).playsNow)
        assertEquals(9_000L, paused.movedTo(9_000, 6).positionMs)
    }
}
