package com.dewijones92.totum.kids

import kotlin.math.log10

internal object Loudness {
    const val OF_THE_CLIPS = -20.0

    private const val BLOCK = OwnTake.RATE / 10
    private const val STEP = BLOCK / 4
    private const val SILENCE = -70.0
    private const val BELOW_THE_REST = 10.0
    private const val OFFSET = -0.691
    private const val POWER_DB = 10.0
    private const val ALMOST_NOTHING = 1e-12

    private val HEAD = Filter(
        b = doubleArrayOf(1.53512485958697, -2.69169618940638, 1.19839281085285),
        a = doubleArrayOf(-1.69065929318241, 0.73248077421585),
    )
    private val LOW_CUT = Filter(
        b = doubleArrayOf(1.0, -2.0, 1.0),
        a = doubleArrayOf(-1.99004745483398, 0.99007225036621),
    )

    fun of(samples: DoubleArray): Double {
        val heard = LOW_CUT.over(HEAD.over(samples))
        val block = minOf(BLOCK, heard.size)
        val powers = (0..heard.size - block step STEP).map { start ->
            (start until start + block).sumOf { heard[it] * heard[it] } / block
        }
        val sounding = powers.filter { level(it) > SILENCE }
        if (sounding.isEmpty()) return SILENCE
        val gate = level(sounding.average()) - BELOW_THE_REST
        return level(sounding.filter { level(it) > gate }.average())
    }

    private fun level(power: Double) = OFFSET + POWER_DB * log10(power + ALMOST_NOTHING)

    private class Filter(private val b: DoubleArray, private val a: DoubleArray) {
        fun over(samples: DoubleArray): DoubleArray {
            var first = 0.0
            var second = 0.0
            return DoubleArray(samples.size) {
                val x = samples[it]
                val y = b[0] * x + first
                first = b[1] * x - a[0] * y + second
                second = b[2] * x - a[1] * y
                y
            }
        }
    }
}
