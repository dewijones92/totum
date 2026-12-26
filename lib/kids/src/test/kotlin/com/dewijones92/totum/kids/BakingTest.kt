package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BakingTest {
    private val middle = Dot(0.5f, 0.5f)
    private val round = listOf(Dot(0.9f, 0.5f), Dot(0.5f, 0.9f), Dot(0.1f, 0.5f), Dot(0.5f, 0.1f))
    private val berry = Topping("🍓", middle)

    private fun eggsIn() = (0 until Baking.MOST_EGGS).fold(Baking.of(Voyage())) { baking, egg -> baking.crack(egg) }

    private fun stirred() = (0..1 + 4 * Stirring.ENOUGH.toInt()).fold(eggsIn()) { baking, at ->
        baking.stir(round[at % round.size], middle)
    }

    @Test
    fun `eggs, spoon and oven follow each other, each when the one before is done`() {
        assertEquals(BakingStep.EGGS, Baking.of(Voyage()).crack(egg = 0).step)
        assertEquals(BakingStep.STIR, eggsIn().step)
        assertEquals(BakingStep.OVEN, stirred().step)
        val baked = stirred().bake(layers = 2)
        assertEquals(BakingStep.ICING, baked.step)
        assertEquals(2, baked.cake.layers)
    }

    @Test
    fun `icing and fruit end only when the child says so`() {
        assertEquals(listOf(BakingStep.ICING, BakingStep.FRUIT), BakingStep.entries.filter { it.free })
        val fruit = stirred().bake(layers = 1).decorated()
        assertEquals(BakingStep.FRUIT, fruit.step)
        assertEquals(BakingStep.CANDLES, fruit.decorated().step)
    }

    @Test
    fun `the cake gets as many candles as the birthday has, and not one more`() {
        val last = stirred().bake(layers = 1).decorated().decorated().copy(candles = 2)
        assertFalse(last.candle(0).finished)
        assertTrue(last.candle(0).candle(1).finished)
        assertEquals(2, last.candle(0).candle(1).candle(2).cake.candles)
    }

    @Test
    fun `the egg and the candle that were used are the ones that are gone, and one counts only once`() {
        val last = Baking.of(Voyage()).crack(egg = 2)
        assertEquals(setOf(2), last.cracked)
        assertEquals(last, last.crack(egg = 2))
        val candles = stirred().bake(layers = 1).decorated().decorated().copy(candles = 3)
        assertEquals(setOf(1), candles.candle(1).onTheCake)
        assertEquals(1, candles.candle(1).candle(1).cake.candles)
    }

    @Test
    fun `a gesture that belongs to another step changes nothing`() {
        val start = Baking.of(Voyage())
        assertEquals(start, start.stir(round[0], middle).bake(layers = 2).decorated().candle(0))
    }

    @Test
    fun `whoever comes back goes on from where the cake was`() {
        fun back(cake: Cake) = Baking.of(Voyage(train = Stop.BAKERY, luggage = Luggage(cake = cake))).step
        assertEquals(BakingStep.EGGS, back(Cake()))
        assertEquals(BakingStep.ICING, back(Cake(layers = 2)))
        assertEquals(BakingStep.FRUIT, back(Cake(layers = 2, toppings = listOf(berry))))
        assertEquals(BakingStep.CANDLES, back(Cake(layers = 2, toppings = listOf(berry), candles = 1)))
    }

    @Test
    fun `whoever bakes ahead of the train goes on from where the cake was too`() {
        fun back(cake: Cake) = Baking.of(Voyage(train = Stop.PATCH, luggage = Luggage(cake = cake)))
        assertEquals(BakingStep.FRUIT, back(Cake(layers = 2, toppings = listOf(berry))).step)
        val begun = back(Cake(layers = 2, toppings = listOf(berry), candles = 1))
        assertEquals(BakingStep.CANDLES, begun.step)
        assertEquals(1, begun.cake.candles)
        assertEquals(setOf(0), begun.onTheCake)
    }

    @Test
    fun `when the train comes to a finished cake the child goes on with it, and nothing ends by itself`() {
        val done = Cake(layers = 2, toppings = listOf(berry), candles = 3)
        val here = Baking.of(Voyage(train = Stop.BAKERY, luggage = Luggage(cake = done), candles = 3))
        assertEquals(BakingStep.ICING, here.step)
        assertFalse(here.finished)
        assertEquals("its candles stay on", done, here.cake)
        assertTrue("two touches of the train take it along", here.decorated().decorated().finished)
    }

    @Test
    fun `a cake that has travelled on is painted again, and its candles are put on anew`() {
        val done = Cake(layers = 2, toppings = listOf(berry), candles = 3)
        val again = Baking.of(Voyage(train = Stop.FLIGHT, luggage = Luggage(cake = done)))
        assertEquals(BakingStep.ICING, again.step)
        assertEquals(done.copy(candles = 0), again.cake)
    }
}
