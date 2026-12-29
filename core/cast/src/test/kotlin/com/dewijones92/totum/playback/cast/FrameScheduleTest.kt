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

    /**
     * Each picture as it is stored: when it is meant to be shown, and what the reader says. A decoder holds some
     * back, so it has read three more when it gives one.
     */
    private fun places(isCountedOn: Boolean, stored: List<Pair<Long, Long>>): List<Long> {
        val order = PictureOrder(isCountedOn)
        val marked = mutableListOf<Long>()
        fun read(upTo: Int) = stored.take(upTo).drop(marked.size).forEach { marked += order.marked(it.second * 1_000) }
        return stored.indices.sortedBy { stored[it].first }.mapIndexed { shown, at ->
            read(upTo = shown + 4)
            order.placeOf(marked[at]) / 1_000
        }
    }

    /** Two pictures out of three are stored after the one that is shown after them. */
    private fun anOldFilm(pictures: Int, isWritten: (Int) -> Boolean): List<Pair<Long, Long>> {
        val meant = listOf(0L) + (0 until pictures / 3).flatMap { listOf(it * 3 + 3L, it * 3 + 1L, it * 3 + 2L) }
        var said = 0L
        return meant.mapIndexed { stored, shown ->
            said = if (isWritten(stored)) shown * 40 else said + 40
            shown * 40 to said
        }
    }

    @Test
    fun `times that are all written down stay as they are`() {
        val film = listOf(0L, 133, 33, 67, 3_000, 3_017, 3_034, 3_084, 3_117)

        assertEquals(film.sorted(), places(isCountedOn = false, stored = film.map { it to it }))
    }

    @Test
    fun `where few times are written down every picture is at its place`() {
        val ways = mapOf<String, (Int) -> Boolean>(
            "the first" to { it == 0 },
            "one in twelve" to { it % 12 == 0 },
            "one in seven" to { it % 7 == 0 },
            "all but those stored late" to { it == 0 || it % 3 == 1 },
        )
        ways.forEach { (which, isWritten) ->
            val places = places(isCountedOn = true, stored = anOldFilm(300, isWritten))
            assertEquals(which, (0L..300).map { it * 40 }, places)
        }
    }

    @Test
    fun `without a word about it, times that run backwards still lose no picture`() {
        val places = places(isCountedOn = false, stored = anOldFilm(300) { it % 7 == 0 })

        assertEquals(places.sorted().distinct(), places)
        assertTrue("$places", places.zip((0L..300).map { it * 40 }).all { (now, meant) -> now - meant in -10..120 })
    }

    @Test
    fun `a film that began too late catches up without a picture out of order`() {
        val late = listOf(0L to 120L) + (1L..40).map { it * 40 to it * 40 }
        val places = places(isCountedOn = false, stored = late)

        assertEquals(places.sorted().distinct(), places)
        assertTrue("$places", places.zipWithNext().all { (a, b) -> b - a in 30..45 })
        assertEquals(1_600L, places.last())
    }
}
