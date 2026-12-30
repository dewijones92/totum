package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

class LoudnessMeterTest {

    private fun tone(seconds: Int, db: Double, rate: Int, channels: Int): ShortArray {
        val amplitude = 10.0.pow(db / 20) * 32_767
        return ShortArray(seconds * rate * channels) { k ->
            (sin(2 * PI * 1_000 * (k / channels) / rate) * amplitude).toInt().toShort()
        }
    }

    private fun lufs(rate: Int, channels: Int, vararg parts: ShortArray): Double? {
        val meter = LoudnessMeter(rate, channels)
        parts.forEach { part ->
            for (at in part.indices step 4_096 * channels) {
                val piece = part.copyOfRange(at, minOf(part.size, at + 4_096 * channels))
                meter.add(piece, piece.size)
            }
        }
        return meter.lufs()
    }

    @Test
    fun `the tone of the standard, 23 dB under full in both channels, is -23 LUFS`() {
        assertEquals(-23.0, lufs(48_000, 2, tone(20, -23.0, 48_000, 2))!!, 0.1)
        assertEquals(-23.0, lufs(44_100, 2, tone(20, -23.0, 44_100, 2))!!, 0.1)
        assertEquals(-33.0, lufs(48_000, 2, tone(20, -33.0, 48_000, 2))!!, 0.1)
    }

    @Test
    fun `what is far quieter than the rest does not count, as in the standard`() {
        val quiet = tone(10, -36.0, 48_000, 2)
        val loud = tone(60, -23.0, 48_000, 2)
        assertEquals(-23.0, lufs(48_000, 2, quiet, loud, quiet)!!, 0.1)
    }

    @Test
    fun `silence has no loudness`() {
        assertNull(lufs(48_000, 2, ShortArray(48_000 * 4)))
        assertNull(LoudnessMeter(48_000, 2).lufs())
    }
}
