package com.dewijones92.totum.ui.player

import com.dewijones92.totum.karaoke.SungLine
import com.dewijones92.totum.karaoke.SungPart
import org.junit.Assert.assertEquals
import org.junit.Test

class SongClockTest {

    private var now = 50_000L
    private val clock = SongClock { now }

    private fun after(ms: Long): Long {
        now += ms
        return clock.positionMs
    }

    @Test
    fun `it goes on between two reports, at the speed of the song`() {
        clock.told(10_000, playing = true, speed = 1f)
        assertEquals(10_250, after(250))

        clock.told(10_250, playing = true, speed = 0.5f)
        assertEquals(10_350, after(200))
    }

    @Test
    fun `a report that is a little late does not move it back, and a jump is followed`() {
        clock.told(10_000, playing = true, speed = 1f)
        now += 500
        clock.told(10_470, playing = true, speed = 1f)
        assertEquals(10_500, clock.positionMs)

        clock.told(3_000, playing = true, speed = 1f)
        assertEquals(3_100, after(100))
    }

    @Test
    fun `it stands still in a pause, at the place the player says`() {
        clock.told(10_000, playing = true, speed = 1f)
        now += 300
        clock.told(10_280, playing = false, speed = 1f)
        assertEquals(10_280, after(9_000))

        clock.told(10_280, playing = true, speed = 1f)
        assertEquals(10_380, after(100))
    }

    @Test
    fun `the line that is sung changes when the next one starts, and the first is there before the song`() {
        val lines = listOf(
            SungLine(listOf(SungPart("tin", 1_000, 2_000))),
            SungLine(listOf(SungPart("boat", 5_000, 6_000))),
        )
        val place = SungPlace(lines)

        val seen = listOf(0L, 1_500, 4_999, 5_500).map { at ->
            place.at(at)
            place.line to place.sung
        }

        assertEquals(listOf(0 to 0f, 0 to 0.5f, 0 to 1f, 1 to 0.5f), seen)
    }
}
