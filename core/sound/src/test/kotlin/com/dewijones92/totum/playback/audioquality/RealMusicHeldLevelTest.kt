package com.dewijones92.totum.playback.audioquality

import com.dewijones92.totum.playback.KWeighting
import com.dewijones92.totum.playback.LoudnessMeter
import com.dewijones92.totum.playback.SongLevel
import com.dewijones92.totum.playback.audioquality.RealSpeech.RATE
import com.dewijones92.totum.playback.audioquality.RealSpeech.boosted
import com.dewijones92.totum.playback.audioquality.RealSpeech.decode
import com.dewijones92.totum.playback.audioquality.RealSpeech.gained
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.File
import kotlin.math.abs
import kotlin.math.log10

class RealMusicHeldLevelTest {

    @Test
    fun `a real piece keeps its quiet and its loud parts, and never moves more than with Auto`() {
        val folder = System.getenv("TOTUM_REAL_MUSIC")
        assumeNotNull(folder)
        for (name in listOf("quartet", "overture")) {
            val whole = decode(File(folder, "$name.mp3"))
            val piece = whole.copyOf(minOf(whole.size, SECONDS * RATE))
            for (quieter in listOf(0.0, -10.0)) check("$name at ${quieter}dB", gained(piece, quieter))
        }
    }

    private fun check(name: String, input: ShortArray) {
        val lufs = LoudnessMeter(RATE, 1).run {
            add(input, input.size)
            checkNotNull(lufs())
        }
        val held = boosted(input, held = SongLevel.gainFor(lufs))
        val before = shortTerm(input)
        val heldLift = lift(before, shortTerm(held.output))
        val autoLift = lift(before, shortTerm(boosted(input).output))
        val heldMove = mostWithinASecond(heldLift)
        val autoMove = mostWithinASecond(autoLift)
        val drift = heldLift.max() - heldLift.min()
        println("$name: ${lufs}LUFS, held moves ${heldMove}dB in 1 s and ${drift}dB in all, Auto ${autoMove}dB in 1 s")

        assertEquals("$name clipped", 0L, held.clipped)
        assertTrue("$name moved ${heldMove}dB within a second", heldMove <= MOST_MOVE_DB)
        assertTrue("$name moved ${heldMove}dB within a second, Auto only $autoMove", heldMove <= autoMove)
        assertTrue("$name drifted by ${drift}dB", drift <= MOST_DRIFT_DB)
    }

    private fun lift(before: List<Double>, after: List<Double>): List<Double> =
        before.indices.filter { before[it] > AUDIBLE_LUFS }.map { after[it] - before[it] }

    private fun mostWithinASecond(lift: List<Double>): Double = lift.zipWithNext { a, b -> abs(b - a) }.max()

    private fun shortTerm(samples: ShortArray): List<Double> {
        val weighting = KWeighting(RATE)
        val perSecond = DoubleArray(samples.size / RATE)
        for (k in 0 until perSecond.size * RATE) {
            val heard = weighting.next(samples[k] / FULL_SCALE)
            perSecond[k / RATE] += heard * heard / RATE
        }
        return perSecond.toList().windowed(WINDOW_SECONDS) { 10 * log10(it.average() + SILENCE) }
    }

    private companion object {
        const val SECONDS = 180
        const val WINDOW_SECONDS = 3
        const val AUDIBLE_LUFS = -60.0
        const val FULL_SCALE = 32_768.0
        const val SILENCE = 1e-12
        const val MOST_MOVE_DB = 2.0
        const val MOST_DRIFT_DB = 3.0
    }
}
