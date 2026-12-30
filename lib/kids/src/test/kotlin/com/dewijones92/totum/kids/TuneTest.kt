package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TuneTest {
    @Test
    fun `both hands of a tune play equally long`() {
        Tune.entries.forEach { assertTrue(it.name, it.inTime) }
    }

    @Test
    fun `a note sounds as high as it is written`() {
        assertEquals(440.0, Tune.hertz("A4"), 0.001)
        assertEquals(261.63, Tune.hertz("C4"), 0.01)
        assertEquals(466.16, Tune.hertz("Bb4"), 0.01)
    }

    @Test
    fun `a tune stays far under the words and ends in silence, so it can begin again`() {
        Tune.entries.forEach { tune ->
            val sound = tune.played()
            val twice = DoubleArray(sound.size * 2) { sound[it / 2] / 32_768.0 }
            val under = Loudness.OF_THE_CLIPS - Loudness.of(twice)
            assertTrue("${tune.name} is $under dB under the words", under in 10.0..22.0)
            assertTrue("${tune.name} ends loud", sound.takeLast(20).all { abs(it.toInt()) < 40 })
            assertEquals(sound.size, tune.steps * tune.beatMs / 2 * Tune.RATE / 1_000)
        }
    }

    @Test
    fun `the party keeps the beat Mango dances to, and no two places sound alike`() {
        assertEquals(520, Tune.PARTY.beatMs)
        assertEquals(Tune.entries.size, Tune.entries.map { it.played().toList() }.toSet().size)
    }
}
