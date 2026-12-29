package com.dewijones92.totum.cli.serve.cast.receivers

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class EarTest {

    private fun tone(pitch: Int, loud: Double) = ByteArray(960 * 2).also { bytes ->
        for (n in 0 until 960) {
            val value = (loud * 32_767 * sin(2 * PI * pitch * n / 48_000)).toInt()
            bytes[n * 2] = value.toByte()
            bytes[n * 2 + 1] = (value shr 8).toByte()
        }
    }

    @Test
    fun `it tells the two pitches apart, and neither from silence or another sound`() {
        assertEquals(440, Ear.pitchOf(tone(440, 0.1)))
        assertEquals(880, Ear.pitchOf(tone(880, 0.02)))
        assertEquals(null, Ear.pitchOf(tone(440, 0.001)))
        assertEquals(null, Ear.pitchOf(tone(2_000, 0.5)))
        assertEquals(null, Ear.pitchOf(ByteArray(1_920)))
    }
}
