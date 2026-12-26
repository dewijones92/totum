package com.dewijones92.totum.kids

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class NoiseTest {
    @Test
    fun `every sound of a thing is short and soft, and does not start with a bang`() {
        Noise.entries.forEach { noise ->
            val sound = noise.sound()
            assertTrue("$noise", sound.size <= OwnTake.RATE)
            assertTrue("$noise", sound.take(OwnTake.RATE / 2_000).all { abs(it.toInt()) < Short.MAX_VALUE / 10 })
            assertTrue("$noise", abs(sound.last().toInt()) < 200)
        }
    }

    @Test
    fun `every sound of a thing is quieter than the words`() {
        Noise.entries.forEach { noise ->
            val loud = Loudness.of(noise.sound().map { it / 32_768.0 }.toDoubleArray())
            assertTrue("$noise at $loud", loud < Loudness.OF_THE_CLIPS - 5.5)
        }
    }
}
