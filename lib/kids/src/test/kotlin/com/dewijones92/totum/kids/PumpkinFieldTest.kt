package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PumpkinFieldTest {
    private val pumpkin = Passenger.Ours("🎃", WordId("pumpkin"))
    private val hen = Passenger.Ours("🐔", WordId("hen"))
    private val field = PumpkinField(listOf(Find(pumpkin, Dot(0.5f, 0.3f)), Find(hen, Dot(0.8f, 0.6f))))

    @Test
    fun `what the tractor reaches hops on, and the next one is asked for`() {
        assertEquals(pumpkin, field.asked?.what)
        val reached = field.drive(Dot(0.3f, 0.5f)).drive(Dot(0.5f, 0.35f))
        assertEquals(listOf(pumpkin), reached.aboard)
        assertEquals(hen, reached.asked?.what)
    }

    @Test
    fun `another one than was asked for hops on too, and nothing is wrong`() {
        val reached = field.drive(Dot(0.8f, 0.6f))
        assertEquals(listOf(hen), reached.aboard)
        assertEquals("the pumpkin is still asked for", pumpkin, reached.asked?.what)
        assertTrue(reached.drive(Dot(0.5f, 0.3f)).done)
    }

    @Test
    fun `nobody hops on twice, and the gate reaches nobody`() {
        assertTrue(field.drive(PumpkinField.GATE).aboard.isEmpty())
        val there = Dot(0.5f, 0.3f)
        assertEquals(1, field.drive(there).drive(there).aboard.size)
    }

    @Test
    fun `a pumpkin stays only in the wagon of its size, in any order`() {
        val tried = Loading().put(PumpkinSize.BIG, PumpkinSize.SMALL)
        assertEquals("it rolls back, and nothing else happens", Loading(), tried)
        val two = tried.put(PumpkinSize.BIG, PumpkinSize.BIG).put(PumpkinSize.SMALL, PumpkinSize.SMALL)
        assertEquals(PumpkinSize.MIDDLE, two.asked)
        assertFalse(two.done)
        assertTrue(two.put(PumpkinSize.MIDDLE, PumpkinSize.MIDDLE).done)
    }
}
