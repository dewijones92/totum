@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

internal data class Tone(
    val startsMs: Int,
    val lastsMs: Int,
    val fromHz: Double = 0.0,
    val toHz: Double = fromHz,
    val loud: Double = 1.0,
    val breath: Double = 0.04,
    val wobbleHz: Double = 0.0,
    val struck: Boolean = false,
    val bright: Double = 1.0,
    val pure: Boolean = false,
)

internal object Synth {
    const val RATE = OwnTake.RATE
    const val UNDER_THE_WORDS = 6.0
    const val HIGHEST = 0.3

    fun played(tones: List<Tone>): ShortArray {
        val sound = DoubleArray(tones.maxOf { it.startsMs + it.lastsMs } * RATE / 1_000)
        tones.forEach { it.addTo(sound) }
        val quieter = 10.0.pow((Loudness.OF_THE_CLIPS - UNDER_THE_WORDS - Loudness.of(sound)) / 20)
        val gain = minOf(quieter, HIGHEST / sound.maxOf { abs(it) }.coerceAtLeast(1e-6))
        return ShortArray(sound.size) { (sound[it] * gain * Short.MAX_VALUE).toInt().toShort() }
    }

    private fun Tone.addTo(sound: DoubleArray) {
        val random = Random(startsMs * 31 + lastsMs)
        val first = startsMs * RATE / 1_000
        val count = minOf(lastsMs * RATE / 1_000, sound.size - first)
        var turned = 0.0
        var air = 0.0
        repeat(count) { nth ->
            val share = nth / count.toDouble()
            val wobble = 1 + 0.035 * sin(2 * PI * wobbleHz * nth / RATE)
            turned += 2 * PI * (fromHz + (toHz - fromHz) * share * share * (3 - 2 * share)) * wobble / RATE
            air += bright * (random.nextDouble(-1.0, 1.0) - air)
            sound[first + nth] += (voice(turned) + air * breath) * swell(share, nth) * loud
        }
    }

    private fun Tone.voice(turned: Double) = when {
        fromHz == 0.0 -> 0.0
        pure -> sin(turned)
        else -> sin(turned) + 0.42 * sin(2 * turned) + 0.2 * sin(3 * turned) + 0.08 * sin(4 * turned)
    }

    private fun Tone.swell(share: Double, nth: Int) =
        if (struck) {
            minOf(1.0, nth / (RATE * SOFT_START)) * (exp(-5 * share) - exp(-5.0))
        } else {
            tanh(sin(PI * share) * 3.2)
        }

    private const val SOFT_START = 0.004
}
