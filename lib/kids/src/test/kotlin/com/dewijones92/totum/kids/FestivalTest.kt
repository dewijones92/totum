package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FestivalTest {
    private fun Voyage.rides(times: Int) =
        (0 until times * Stop.entries.size).fold(this) { voyage, _ -> voyage.finished(voyage.train, voyage.luggage) }

    @Test
    fun `the train climbs the rainbow by small steps, never back, and everybody gets on`() {
        val begun = RainbowRide()
        assertEquals("a finger that lands far away does not throw the train there", begun, begun.to(0.9f))
        val some = begun.to(0.15f)
        assertEquals(1, some.aboard)
        assertEquals(some, some.to(0.05f))
        val stepped = generateSequence(begun, RainbowRide::onward).take(RainbowRide.GUESTS + 2).toList()
        assertEquals((0..RainbowRide.GUESTS).toList() + RainbowRide.GUESTS, stepped.map(RainbowRide::aboard))
        assertTrue(stepped.last().done)
        assertEquals(RainbowRide.GUESTS, Festival.GUESTS.size)
        Festival.GUESTS.forEach { Words[it.word] }
    }

    @Test
    fun `a finger that is lifted a little before the end still brings the train over`() {
        fun driven(until: Float) = (1..50).fold(RainbowRide()) { ride, nth -> ride.to(until * nth / 50) }
        listOf(0.94f, 0.999999f, 1f).forEach { assertTrue("lifted at $it", driven(it).done) }
        val halfway = driven(0.9f)
        assertFalse("the last guest has only just got on", halfway.done)
        assertEquals(RainbowRide.GUESTS, halfway.aboard)
        assertTrue(halfway.to(1f).done)
    }

    @Test
    fun `the festival has no colour of its own, and it comes when all six are back`() {
        assertEquals(Voyage.COLOURS, Chapter.entries.size - 1)
        val before = Voyage().let { first ->
            generateSequence(first) { it.finished(it.train, it.luggage) }.first { it.train.chapter == Chapter.FESTIVAL }
        }
        assertEquals(List(Voyage.COLOURS) { 1f }, before.rainbow)
    }

    @Test
    fun `in a new round every colour stays and gets its stars`() {
        assertEquals(List(Voyage.COLOURS) { 0f }, Voyage(train = Stop.PIANO).starred)
        val second = Voyage().rides(1)
        assertEquals(1, second.ride)
        assertEquals(List(Voyage.COLOURS) { 1f }, second.rainbow)
        assertEquals(List(Voyage.COLOURS) { 0f }, second.starred)
        val later = Chapter.BIRTHDAY.stops.fold(second) { now, stop -> now.finished(stop, now.luggage) }
        assertEquals(1f, later.starred.first())
        assertEquals(0f, later.starred[1])
    }

    @Test
    fun `the melody and the cake last until the next ones are made`() {
        val made = Voyage(melody = listOf(1, 2, 3))
        assertEquals(listOf(1, 2, 3), Voyage.decode(Voyage.encode(made)).rides(1).melody)
        assertEquals(emptyList<Int>(), Voyage.decode("{}").melody)
    }
}
