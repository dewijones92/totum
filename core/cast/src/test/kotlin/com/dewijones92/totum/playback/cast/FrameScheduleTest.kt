package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class FrameScheduleTest {

    private fun shown(startMs: Long, endMs: Long, fps: Int, times: List<Long>): List<Long> {
        val schedule = FrameSchedule(startMs * 1_000, endMs * 1_000, fps)
        val out = ArrayList<Long>()
        times.forEach { at ->
            out += schedule.holesBefore(at * 1_000).map { it / 1_000 }
            if (schedule.takes(at * 1_000)) out += at
        }
        return out + schedule.rest().map { it / 1_000 }
    }

    @Test
    fun `a film of 25 pictures a second goes out as it is`() {
        val film = (0L until 2_000 step 40).toList()
        assertEquals(film, shown(0, 2_000, 30, film))
    }

    @Test
    fun `of 60 a second every other one goes out when 30 is the most`() {
        val film = (0 until 60).map { it * 1_000L / 60 }
        assertEquals(30, shown(0, 1_000, 30, film).size)
        assertEquals(60, shown(0, 1_000, 60, film).size)
    }

    @Test
    fun `what lies before the start is left out`() =
        assertEquals(listOf(4_000L, 4_040L), shown(4_000, 4_080, 30, listOf(3_920, 3_960, 4_000, 4_040)))

    @Test
    fun `a picture that stands still is shown again every second`() =
        assertEquals(listOf(0L, 1_000, 2_000, 3_000, 3_500), shown(0, 3_600, 30, listOf(0, 3_500)))

    @Test
    fun `a picture that ends early stays up until the sound ends`() =
        assertEquals(listOf(0L, 40, 1_000, 2_000), shown(0, 3_000, 30, listOf(0, 40)))

    @Test
    fun `a picture that begins late is up from the start`() =
        assertEquals(listOf(0L, 1_000, 2_000, 2_500, 2_540), shown(0, 2_580, 30, listOf(2_500, 2_540)))

    @Test
    fun `no film leaves a hole of more than a second, and time never runs back`() {
        val random = Random(324)
        repeat(500) {
            var at = random.nextLong(0, 9_000)
            val film = List(random.nextInt(0, 60)) { at.also { at += random.nextLong(1, 2_500) } }
            val out = shown(0, 60_000, 30, film)
            assertEquals(out.sorted().distinct(), out)
            assertTrue("$film -> $out", out.first() <= 100)
            assertTrue("$film -> $out", (out + 60_000L).zipWithNext().all { (a, b) -> b - a <= 1_100 })
        }
    }
}
