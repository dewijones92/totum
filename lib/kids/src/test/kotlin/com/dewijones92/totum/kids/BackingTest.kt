package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class BackingTest {
    @Test
    fun `every tune is quieter than the words and ends as softly as it begins, so that it can go round`() {
        Backing.entries.forEach { backing ->
            val sound = backing.sound
            val loud = Loudness.of(sound.map { it / 32_768.0 }.toDoubleArray())
            assertTrue("$backing at $loud", loud < Loudness.OF_THE_CLIPS - 5.5)
            assertTrue("$backing", (sound.take(20) + sound.takeLast(20)).all { abs(it.toInt()) < 400 })
            assertTrue("$backing", sound.size in 5 * OwnTake.RATE..16 * OwnTake.RATE)
        }
    }

    @Test
    fun `every place has a tune of its own`() {
        assertEquals(Backing.entries.size, Backing.entries.map { it.sound.toList() }.toSet().size)
    }
}
