package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlyingTest {
    private val tune = Tune.of(ride = 2)
    private val begun = Flying.with(tune)
    private val steps = (1..400).map { it / 400f }

    @Test
    fun `left alone the plane flies through every cloud, and the clouds are the tune`() {
        val heard = mutableListOf<PianoKey>()
        val there = steps.fold(begun) { now, flown ->
            now.on(flown, now.copy(flown = flown).ahead()).also { next ->
                heard += (next.touched - now.touched).sorted().map { next.clouds[it].key }
            }
        }
        assertEquals(tune.keys, heard)
        assertTrue(there.arrived)
    }

    @Test
    fun `a finger that flies past the clouds misses them, and the plane arrives all the same`() {
        val there = steps.fold(begun) { now, flown -> now.on(flown, 1f) }
        assertTrue(there.touched.size < tune.keys.size)
        assertTrue(there.arrived)
    }

    @Test
    fun `a cloud sounds once, and a higher note is a higher cloud`() {
        val once = begun.on(0.13f, begun.clouds.first().high)
        assertEquals(setOf(0), once.touched)
        assertEquals(once.touched, once.on(0.13f, begun.clouds.first().high).touched)
        assertEquals(begun.clouds.sortedBy { it.key }, begun.clouds.sortedByDescending { it.high })
    }
}
