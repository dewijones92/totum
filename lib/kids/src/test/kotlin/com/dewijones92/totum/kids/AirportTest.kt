package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AirportTest {
    @Test
    fun `a case goes only into the hole of its shape, in any order, and the cake goes last`() {
        val begun = Airport.of(ride = 0)
        assertEquals("it rolls back", begun, begun.put(CaseShape.ROUND, CaseShape.SQUARE))
        assertEquals("not before the cases", begun, begun.putTheCake())
        val loaded = begun.cases.reversed().fold(begun) { now, case -> now.put(case, case) }
        assertTrue(loaded.cakeIsNext)
        assertFalse(loaded.done)
        assertTrue(loaded.putTheCake().done)
    }

    @Test
    fun `each ride has more shapes, and no hole is right under its case`() {
        val rides = (0..6).map(Airport::of)
        assertEquals(listOf(3, 4, 5, 5, 5, 5, 5), rides.map { it.cases.size })
        rides.forEach { airport ->
            assertEquals(airport.cases.toSet(), airport.holes.toSet())
            assertTrue("$airport", airport.cases.zip(airport.holes).none { (case, hole) -> case == hole })
        }
    }
}
