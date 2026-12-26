@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

import kotlin.math.pow

public enum class Backing(private val home: Double, private val beatMs: Int, private val line: String) {
    MAP(261.63, 420, "0.4.7.4.9.7.4.2.0.4.7.9.7.4.2.0."),
    PATCH(293.66, 360, "0.0.7.7.9.7.4...2.4.7.4.2.0.0..."),
    BAKERY(349.23, 400, "4.2.0.2.4.4.4...2.2.2...4.7.7..."),
    GAMES(329.63, 440, "7...4.2.0...2.4.7...9.7.4.2.0..."),
    ;

    public val sound: ShortArray by lazy { Synth.played(tones()) }

    private fun tones(): List<Tone> {
        val step = beatMs / 2
        val whole = line.length * step
        val high = line.mapIndexedNotNull { nth, sign ->
            val higher = sign.digitToIntOrNull() ?: return@mapIndexedNotNull null
            val lasts = minOf(RINGS_MS, whole - nth * step)
            Tone(nth * step, lasts, hz(higher + 12), pure = true, breath = 0.0, struck = true)
        }
        val low = (0 until line.length step 8).map { nth ->
            val lasts = minOf(8 * step, whole - nth * step)
            Tone(nth * step, lasts, hz(if (nth / 8 % 2 == 0) 0 else -5), loud = 0.6, pure = true, breath = 0.0)
        }
        return high + low
    }

    private fun hz(semitones: Int) = home * 2.0.pow(semitones / 12.0)

    private companion object {
        const val RINGS_MS = 1_100
    }
}
