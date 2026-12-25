package com.dewijones92.totum.kids

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

class OwnTakeTest {
    private val room = Random(1)

    private fun quiet(ms: Int, db: Double = -70.0): List<Short> {
        val most = 32_768 * 10.0.pow(db / 20)
        return List(ms * PER_MS) { (room.nextDouble(-most, most)).toInt().toShort() }
    }

    private fun tone(ms: Int, db: Double, hz: Double = 997.0): List<Short> {
        val most = 32_767 * 10.0.pow(db / 20)
        return List(ms * PER_MS) { (most * sin(2 * PI * hz * it / OwnTake.RATE)).toInt().toShort() }
    }

    private fun tidied(vararg parts: List<Short>) = OwnTake.tidied(parts.toList().flatten().toShortArray())

    private fun ms(samples: ShortArray) = samples.size / PER_MS

    private fun loudness(samples: ShortArray) =
        Loudness.of(DoubleArray(samples.size) { samples[it] / 32_768.0 })

    private fun peak(samples: ShortArray) = 20 * log10(samples.maxOf { abs(it.toInt()) } / 32_768.0)

    @Test
    fun `loudness is measured as the standard says`() {
        assertEquals(-3.0, loudness(tone(1_000, db = 0.0).toShortArray()), 0.1)
        assertEquals(-23.0, loudness(tone(1_000, db = -20.0).toShortArray()), 0.1)
    }

    @Test
    fun `the quiet at both ends goes and the word stays whole`() {
        val word = checkNotNull(tidied(quiet(1_000), tone(500, db = -20.0), quiet(1_500)))
        assertTrue("${ms(word)} ms are left", ms(word) in 500..720)
    }

    @Test
    fun `a pause inside a word is kept`() {
        val word = checkNotNull(tidied(quiet(500), tone(300, -20.0), quiet(200), tone(300, -20.0), quiet(500)))
        assertTrue("${ms(word)} ms are left", ms(word) in 800..1_020)
    }

    @Test
    fun `a tap on the glass before and after the word goes`() {
        val tap = tone(20, db = -12.0)
        val word = checkNotNull(
            tidied(quiet(300), tap, quiet(500), tone(500, -20.0), quiet(500), tap, quiet(300)),
        )
        assertTrue("${ms(word)} ms are left", ms(word) in 500..720)
    }

    @Test
    fun `a quiet voice and a loud one come out as loud as the app's clips`() {
        listOf(-40.0, -20.0, -3.0).forEach { said ->
            val word = checkNotNull(tidied(quiet(500), tone(600, said), quiet(500)))
            assertEquals("said at $said dB", Loudness.OF_THE_CLIPS, loudness(word), 0.5)
        }
    }

    @Test
    fun `it is never louder than the clips, at the peak too`() {
        val shout = (1..15).flatMap { tone(1, db = -20.0) + tone(99, db = -60.0) }
        val word = checkNotNull(tidied(quiet(500, db = -80.0), shout, quiet(500, db = -80.0)))
        assertEquals("raised as far as the peak allows", -1.0, peak(word), 0.05)
        assertTrue("the loudness is ${loudness(word)}", loudness(word) < Loudness.OF_THE_CLIPS)
    }

    @Test
    fun `an empty room is no word`() {
        assertNull(tidied(quiet(2_000)))
        assertNull("a loud but steady room", tidied(quiet(2_000, db = -30.0)))
        assertNull("only a tap", tidied(quiet(1_000), tone(20, -12.0), quiet(1_000)))
        assertNull("a microphone that gives nothing", OwnTake.tidied(ShortArray(OwnTake.MOST_SAMPLES)))
        assertNull(OwnTake.tidied(ShortArray(0)))
    }

    @Test
    fun `a word is found in a room with a hum`() {
        assertNotNull(tidied(quiet(800, db = -45.0), tone(500, -20.0), quiet(800, db = -45.0)))
    }

    @Test
    fun `the file is an ordinary wave file with the same samples`() {
        val wav = OwnTake.asWav(shortArrayOf(1, -2, 300))
        assertEquals("RIFF", String(wav, 0, 4))
        assertEquals("WAVEfmt ", String(wav, 8, 8))
        assertEquals("data", String(wav, 36, 4))
        assertEquals(44 + 6, wav.size)
        assertArrayEquals(byteArrayOf(1, 0, -2, -1, 44, 1), wav.copyOfRange(44, wav.size))
    }

    private companion object {
        const val PER_MS = OwnTake.RATE / 1_000
    }
}
