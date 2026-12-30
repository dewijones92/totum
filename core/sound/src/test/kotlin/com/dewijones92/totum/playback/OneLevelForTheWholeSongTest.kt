package com.dewijones92.totum.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class OneLevelForTheWholeSongTest {

    private val rate = 44_100

    private fun chord(seconds: Int, peakDb: Double): ShortArray {
        val size = seconds * rate
        val amplitude = 10.0.pow(peakDb / 20) / 3
        return ShortArray(size) { k ->
            val t = k.toDouble() / rate
            val beat = 1 - 0.5 * (t * 2 % 1.0)
            (listOf(220.0, 277.2, 329.6).sumOf { sin(2 * PI * it * t) } * amplitude * beat * 32_767).toInt().toShort()
        }
    }

    private val verse = chord(12, peakDb = -34.0)
    private val chorus = chord(12, peakDb = -16.0)
    private val song = verse + chorus + verse

    private fun played(input: ShortArray, mode: VolumeBoost, held: Float?, chunk: Int = 4_410): ShortArray {
        val boost = LoudnessBoost(rate, 1).apply {
            level = mode
            heldGain = held
        }
        val out = ArrayList<Short>(input.size)
        for (at in input.indices step chunk) {
            val piece = input.copyOfRange(at, minOf(input.size, at + chunk))
            boost.process(piece, piece.size).let { made -> repeat(boost.outputSamples) { out += made[it] } }
        }
        boost.drain().let { made -> repeat(boost.outputSamples) { out += made[it] } }
        assertEquals("clipped", 0L, boost.clippedSamples)
        return out.toShortArray()
    }

    private fun ShortArray.db(fromSecond: Int, toSecond: Int): Double {
        var sum = 0.0
        for (k in fromSecond * rate until toSecond * rate) sum += this[k].toDouble() * this[k]
        return 20 * log10(sqrt(sum / ((toSecond - fromSecond) * rate)) / 32_768)
    }

    private fun ShortArray.quietToLoud() = db(16, 22) - db(4, 10)

    @Test
    fun `the quiet and the loud part of a song stay as far apart as they were`() {
        for (mode in listOf(VolumeBoost.AUTO, VolumeBoost.EVEN_OUT)) {
            val kept = played(song, mode, held = SongLevel.gainFor(-26.0))
            assertEquals("$mode", song.quietToLoud(), kept.quietToLoud(), 0.2)
            val today = played(song, mode, held = null)
            assertTrue("$mode flattened nothing: the song proves nothing", today.quietToLoud() < song.quietToLoud() - 4)
        }
    }

    @Test
    fun `the level is right from the first moment`() {
        val gain = SongLevel.gainFor(-26.0)
        val out = played(song, VolumeBoost.AUTO, held = gain)

        assertEquals(song.size, out.size)
        for (k in 0 until rate / 20) assertEquals("sample $k", (song[k] * gain).toDouble(), out[k].toDouble(), 2.0)
    }

    @Test
    fun `it does not matter in which pieces the song comes`() {
        val gain = SongLevel.gainFor(-30.0)
        assertArrayEquals(
            played(song, VolumeBoost.AUTO, gain, chunk = 1_013),
            played(song, VolumeBoost.AUTO, gain, chunk = 44_100),
        )
    }

    @Test
    fun `a hard accent is held under the ceiling`() {
        val accent = song.copyOf()
        for (k in 0 until 400) accent[14 * rate + k] = (30_000 * sin(k / 8.0)).toInt().toShort()
        val out = played(accent, VolumeBoost.AUTO, held = SongLevel.gainFor(-32.0))
        assertTrue(out.maxOf { abs(it.toInt()) } <= 32_768 * 0.951)
    }

    @Test
    fun `off is the song itself, and switched on in the middle it comes up without a step`() {
        assertArrayEquals(song, played(song, VolumeBoost.OFF, held = SongLevel.gainFor(-26.0)))

        val boost = LoudnessBoost(rate, 1).apply { heldGain = 4f }
        val steady = ShortArray(rate) { 1_000 }
        boost.process(steady, steady.size)
        boost.level = VolumeBoost.AUTO
        val made = boost.process(steady, steady.size).copyOf(boost.outputSamples)

        assertTrue("starts at ${made[0]}", made[0] < 1_050)
        assertEquals(4_000.0, made.last().toDouble(), 2.0)
        for (k in 1 until made.size) assertTrue("a step at $k", abs(made[k] - made[k - 1]) < 20)
    }

    @Test
    fun `a song is never turned down, and never lifted by more than 20 dB`() {
        assertEquals(1f, SongLevel.gainFor(-6.0), 0f)
        assertEquals(1f, SongLevel.gainFor(-18.0), 0f)
        assertEquals(2f, SongLevel.gainFor(-24.02), 0.001f)
        assertEquals(10f, SongLevel.gainFor(-60.0), 0.0001f)
    }
}
