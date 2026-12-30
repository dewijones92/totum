package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class SeaAndSkyTest {
    @Test
    fun `a whale is full at its number and then the next one is hungry`() {
        val hungry = Serving(listOf(Order(1), Order(2)))
        val second = hungry.give(kind = 7)
        assertEquals(1, second.nth)
        assertEquals(0, second.given)
        assertEquals(1, second.give(0).given)
        val done = second.give(0).give(0)
        assertTrue(done.done)
        assertEquals("nobody is fed too much", done, done.give(0))
    }

    @Test
    fun `the numbers begin small and grow, and no whale asks the same twice`() {
        Step.entries.forEach { step ->
            val asked = SeaAndSky.hungry(step, Random(2)).orders.map(Order::count)
            assertEquals(asked.toSet().size, asked.size)
            assertEquals(asked.sorted(), asked)
            assertTrue(asked.last() <= 3 + step.ordinal / 2)
        }
    }

    @Test
    fun `a line is followed from its beginning, near enough is good enough, and lifting the finger loses nothing`() {
        val tracing = SeaAndSky.ways(Step.FIRST, ride = 0).first()
        assertEquals("the middle is not the beginning", tracing, tracing.to(tracing.way[18]))
        val begun = tracing.to(tracing.way.first())
        assertTrue(begun.reached > 0)
        assertEquals("away from the line nothing happens", begun, begun.to(Dot(3f, 3f)))
        assertTrue(tracing.way.fold(tracing, Tracing::to).done)
        assertTrue(generateSequence(tracing) { it.onward(9) }.first(Tracing::done).next == null)
    }

    @Test
    fun `every line fits its sheet and no two of a visit are the same`() {
        Step.entries.forEach { step ->
            (0..7).forEach { ride ->
                val ways = SeaAndSky.ways(step, ride).map(Tracing::way)
                assertEquals(ways.size, ways.toSet().size)
                ways.flatten().forEach { assertTrue("$it", it.x in 0f..1f && it.y in 0.05f..0.95f) }
            }
        }
    }

    @Test
    fun `the next ring is always at another height, and a plane that is not there yet just waits`() {
        val rings = SeaAndSky.rings(Step.SIXTH, Random(4))
        assertEquals(6, rings.heights.size)
        rings.heights.zipWithNext().forEach { (one, next) -> assertNotEquals(one, next) }
        val height = checkNotNull(rings.asked)
        assertEquals(rings, rings.fly(height + 0.2f))
        assertEquals(1, rings.fly(height + 0.05f).through)
        assertTrue(rings.heights.fold(rings, Rings::fly).done)
    }

    @Test
    fun `eight rounds begin with eight different lines, and each can be followed to its end`() {
        val ways = (0..7).map { SeaAndSky.ways(Step.FIRST, it).first() }
        assertEquals(8, ways.toSet().size)
        ways.forEach { way ->
            assertTrue("$way", way.way.fold(way, Tracing::to).done)
            way.way.zipWithNext().forEach { (one, next) -> assertTrue("$one $next", next.within(0.13f, one)) }
        }
    }

    @Test
    fun `six rounds show six pictures in the stars, each with a word`() {
        val pictures = (0..5).map { SeaAndSky.stars(Step.SIXTH, it) }
        assertEquals(6, pictures.map(Joining::shows).toSet().size)
        pictures.forEach {
            assertEquals(6, it.stars.toSet().size)
            Words[it.shows.word]
        }
    }

    @Test
    fun `stars are joined in their order`() {
        val stars = SeaAndSky.stars(Step.FIRST, ride = 1)
        assertEquals(4, stars.stars.size)
        assertEquals(stars, stars.touch(2))
        val done = stars.stars.indices.fold(stars, Joining::touch)
        assertTrue(done.done)
        assertNull(done.asked)
        assertFalse(SeaAndSky.stars(Step.FIRST, ride = 2).stars == stars.stars)
    }
}
