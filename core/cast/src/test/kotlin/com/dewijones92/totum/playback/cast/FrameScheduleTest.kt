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

    /** When a picture is meant to be shown, and what the reader says of it. */
    private class Stored(val meantMs: Long, val saidMs: Long, val isLonger: Boolean = false)

    /** In stored order. A decoder holds some back, so it has read three more when it gives one. */
    private fun places(isCountedOn: Boolean, stored: List<Stored>): List<Long> {
        val order = PictureOrder(isCountedOn)
        val marked = mutableListOf<Long>()
        return stored.indices.sortedBy { stored[it].meantMs }.mapIndexed { shown, at ->
            stored.take(shown + 4).drop(marked.size).forEach { marked += order.marked(it.saidMs * 1_000, it.isLonger) }
            order.placeOf(marked[at]) / 1_000
        }
    }

    /** Two pictures out of three are stored after the one that is shown after them. A longer one stays up for 60 ms. */
    private fun anOldFilm(isLonger: (Int) -> Boolean = { false }, isWritten: (Int) -> Boolean): List<Stored> {
        val meant = (0 until PICTURES).runningFold(0L) { ms, shown -> ms + if (isLonger(shown)) 60 else 40 }
        val order = listOf(0) + (0 until PICTURES step 3).flatMap { listOf(it + 3, it + 1, it + 2) }
        var said = 0L
        return order.mapIndexed { stored, shown ->
            said = if (stored == 0 || isWritten(stored)) meant[shown] else said + 40
            Stored(meant[shown], said, isLonger(shown))
        }
    }

    private fun List<Stored>.meant() = map { it.meantMs }.sorted()

    private val fewTimes = mapOf<String, (Int) -> Boolean>(
        "the first" to { false },
        "one in twelve" to { it % 12 == 0 },
        "one in seven" to { it % 7 == 0 },
        "all but those stored late" to { it % 3 == 1 },
        "all" to { true },
    )

    @Test
    fun `times that are all written down stay as they are`() {
        val film = listOf(0L, 133, 33, 67, 3_000, 3_017, 3_034, 3_084, 3_117).map { Stored(it, it) }

        assertEquals(film.meant(), places(isCountedOn = false, stored = film))
    }

    @Test
    fun `where few times are written down every picture is at its place`() = fewTimes.forEach { (which, isWritten) ->
        val film = anOldFilm(isWritten = isWritten)
        assertEquals(which, film.meant(), places(isCountedOn = true, stored = film))
    }

    @Test
    fun `so it is where every other picture stays up longer, and where that comes and goes`() {
        val longer = listOf<(Int) -> Boolean>({ it % 2 == 0 }, { it % 2 == 0 && it / 50 % 2 == 0 })
        longer.forEach { isLonger ->
            fewTimes.forEach { (which, isWritten) ->
                val film = anOldFilm(isLonger, isWritten)
                assertEquals(which, film.meant(), places(isCountedOn = true, stored = film))
            }
        }
    }

    @Test
    fun `without a word about it, times that run backwards still lose no picture`() {
        val film = anOldFilm { it % 7 == 0 }
        val places = places(isCountedOn = false, stored = film)

        assertEquals(places.sorted().distinct(), places)
        assertTrue("$places", places.zip(film.meant()).all { (now, meant) -> now - meant in -10..120 })
    }

    @Test
    fun `a film that is behind its times catches up without a picture out of order`() {
        val film = listOf(Stored(0, 120)) + (1L..40).map { Stored(it * 40, it * 40) }
        val places = places(isCountedOn = true, stored = film)

        assertEquals(places.sorted().distinct(), places)
        assertTrue("$places", places.zipWithNext().all { (a, b) -> b - a in 30..45 })
        assertEquals(1_600L, places.last())
    }

    private companion object {
        const val PICTURES = 300
    }
}
