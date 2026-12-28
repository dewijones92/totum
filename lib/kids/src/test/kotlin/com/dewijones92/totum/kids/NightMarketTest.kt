package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class NightMarketTest {
    @Test
    fun `a customer gets what they asked for and as many as they asked for`() {
        val stall = Serving(listOf(Order(count = 2, kind = 1)))
        assertEquals("not that fruit", stall, stall.give(0))
        assertFalse(stall.fits(0))
        assertTrue(stall.give(1).give(1).done)
        Step.entries.forEach { step ->
            val orders = NightMarket.customers(step, Random(step.ordinal)).orders
            assertEquals(NightMarket.FRUIT.indices.toSet(), orders.map(Order::kind).toSet())
        }
    }

    @Test
    fun `a row of lanterns shows its pattern before it asks`() {
        Step.entries.forEach { step ->
            val pattern = NightMarket.lanterns(step, Random(step.ordinal))
            assertTrue("$pattern", pattern.row.take(pattern.hung).toSet() == pattern.row.toSet())
            val wrong = pattern.colours.first { it != pattern.asked }
            assertEquals(pattern, pattern.hang(wrong))
            val done = generateSequence(pattern) { now -> now.asked?.let(now::hang) }.last()
            assertTrue(done.done)
        }
    }

    @Test
    fun `two paints make the third colour, in any order, and the wrong one stays in its pot`() {
        val mixing = Mixing(listOf(Mixed.PURPLE, Mixed.GREEN))
        assertEquals(mixing, mixing.pour(Paint.YELLOW))
        val half = mixing.pour(Paint.BLUE)
        assertEquals(half, half.pour(Paint.BLUE))
        assertEquals(Paint.RED, half.next)
        val green = half.pour(Paint.RED)
        assertEquals(Mixed.GREEN, green.asked)
        assertEquals(emptySet<Paint>(), green.poured)
        assertTrue(green.pour(Paint.BLUE).pour(Paint.YELLOW).done)
        assertEquals(Mixed.entries.toSet(), NightMarket.paints(Random(1)).wanted.toSet())
        Mixed.entries.forEach { Words[it.word] }
    }

    @Test
    fun `everybody's feeling has something that helps, and what helps nobody is never asked for`() {
        Step.entries.forEach { step ->
            val feelings = NightMarket.feelings(step, Random(step.ordinal))
            assertEquals(Feeling.entries.indices.toList(), feelings.places)
            val unasked = feelings.pieces.filter { it.goesTo == null }
            assertTrue(unasked.all { it.kind - Feeling.entries.size in NightMarket.OTHERS.indices })
        }
        Feeling.entries.forEach { Words[it.word] }
        assertTrue(NightMarket.isShown(Step.FIRST))
        assertFalse(NightMarket.isShown(Step.SIXTH))
    }
}
