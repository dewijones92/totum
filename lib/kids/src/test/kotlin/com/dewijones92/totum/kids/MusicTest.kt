package com.dewijones92.totum.kids

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class MusicTest {
    private val sounds = PianoKey.entries.map { "$it" to it.sound } + GuitarString.entries.map { "$it" to it.sound }

    @Test
    fun `every note is quieter than the words, short, and does not start or stop with a bang`() {
        sounds.forEach { (name, sound) ->
            val loud = Loudness.of(sound.map { it / 32_768.0 }.toDoubleArray())
            assertTrue("$name at $loud", loud < Loudness.OF_THE_CLIPS - 5.5)
            assertTrue(name, sound.size <= OwnTake.RATE)
            assertTrue(name, sound.take(OwnTake.RATE / 2_000).all { abs(it.toInt()) < Short.MAX_VALUE / 10 })
            assertTrue(name, abs(sound.last().toInt()) < 200)
        }
    }

    @Test
    fun `a later ride has a longer tune that begins in the same way`() {
        val tunes = (0..4).map { Tune.of(it).keys }
        assertEquals(listOf(5, 8, 13, 13, 13), tunes.map { it.size })
        tunes.zipWithNext { one, next -> assertEquals(one, next.take(one.size)) }
        assertTrue("the first two lines end at home", tunes.drop(1).all { it.last() == PianoKey.DO })
    }

    @Test
    fun `the key that is asked for goes on, and any other only sounds`() {
        val begun = Playing(Tune(listOf(PianoKey.MI, PianoKey.SOL)))
        assertEquals(begun, begun.press(PianoKey.LA))
        val next = begun.press(PianoKey.MI)
        assertEquals(PianoKey.SOL, next.asked)
        assertTrue(next.press(PianoKey.SOL).done)
        assertEquals(next.press(PianoKey.SOL), next.press(PianoKey.SOL).press(PianoKey.SOL))
    }
}
