package com.dewijones92.totum.kids

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SortingTest {
    private val everyDeal = (0..40).flatMap { seed ->
        Step.entries.flatMap { step ->
            val random = Random(seed)
            listOf(
                "bones" to Valley.bones(step, random),
                "meal" to Valley.meal(step, random),
                "bridge" to Harbour.bridge(step, random),
                "boats" to Harbour.boats(step, random),
                "tower" to Harbour.tower(step, random),
            )
        }
    }

    private fun Sorting.solved(): Sorting =
        generateSequence(this) { now -> now.asked?.let { now.put(it, checkNotNull(now.pieces[it].goesTo)) } }.last()

    @Test
    fun `everything that is dealt can be done, three things or more, in slots of their own`() {
        everyDeal.forEach { (what, deal) ->
            assertTrue("$what $deal", deal.solved().done && !deal.done)
            assertTrue("$what $deal", deal.pieces.size in 3..8)
            assertEquals("$what", deal.pieces.indices.toSet(), deal.slots.toSet())
            assertNotEquals("the right place lies under each", deal.pieces.indices.toList(), deal.slots)
        }
    }

    @Test
    fun `a thing goes only where it belongs, and one that lies there stays`() {
        val shapes = Sorting(listOf(Piece(2, goesTo = 0), Piece(0, goesTo = 1)))
        assertEquals(shapes, shapes.put(0, 1))
        val one = shapes.put(1, 1)
        assertEquals(setOf(1), one.placed)
        assertEquals(0, one.asked)
        assertFalse(one.fits(1, 1))
        assertTrue(one.put(0, 0).done)
    }

    @Test
    fun `where the order counts only the next one fits, and what nobody asks for is never asked`() {
        val meal = Sorting(listOf(Piece(0, 0), Piece(1, 1), Piece(5, goesTo = null)), inOrder = true)
        assertEquals("not yet", meal, meal.put(1, 1))
        val done = meal.put(0, 0).put(1, 1)
        assertTrue(done.done)
        assertFalse(done.fits(2, 0))
    }

    @Test
    fun `it grows with the child and the first time is small`() {
        val random = Random(3)
        fun sizes(deal: (Step, Random) -> Sorting) = Step.entries.map { deal(it, random).pieces.size }
        val deals = listOf(Valley::bones, Valley::meal, Harbour::bridge, Harbour::boats, Harbour::tower)
        deals.map(::sizes).forEach { sizes ->
            assertEquals(sizes.sorted(), sizes)
            assertTrue("$sizes", sizes.first() <= 4 && sizes.last() > sizes.first())
        }
        assertTrue(Valley.foodIsShown(Step.FIRST))
        assertFalse("later the ear is enough", Valley.foodIsShown(Step.SIXTH))
    }

    @Test
    fun `rubbing adds up, and what is clean stays as it is`() {
        val some = Rubbing(many = 2, enough = 1f).rub(0, 0.4f)
        assertEquals(0.4f, some.share(0))
        assertEquals(0, some.asked)
        val one = some.rub(0, 0.7f)
        assertEquals(setOf(0), one.clean)
        assertEquals(one, one.rub(0, 5f))
        assertEquals(1f, one.share(0))
        assertTrue(one.allOf(1).done)
    }

    @Test
    fun `out of the eggs come two dinosaurs and a surprise, each time in another order`() {
        val first = Valley.hatch(0).map(Passenger.Ours::drawn)
        assertEquals(first.toSet(), Valley.hatch(1).map(Passenger.Ours::drawn).toSet())
        assertNotEquals(first, Valley.hatch(1).map(Passenger.Ours::drawn))
        assertEquals(1, first.count { it == "🦆" })
        (Valley.hatch(0) + Valley.FOOD + Harbour.SHAPES + Harbour.BOATS).forEach { Words[it.word] }
    }
}
