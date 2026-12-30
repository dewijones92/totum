package com.dewijones92.totum.playback

import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.tan

internal class KWeighting(rate: Int) {

    private val shelf = headShelf(rate)
    private val low = lowCut(rate)

    fun next(sample: Double): Double = low.next(shelf.next(sample))

    private class Filter(val b0: Double, val b1: Double, val b2: Double, val a1: Double, val a2: Double) {
        private var z1 = 0.0
        private var z2 = 0.0

        fun next(x: Double): Double {
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            return y
        }
    }

    private companion object {
        const val SHELF_HZ = 1681.974450955533
        const val SHELF_Q = 0.7071752369554196
        const val SHELF_DB = 3.999843853973347
        const val SHELF_MIDDLE = 0.4996667741545416
        const val LOW_CUT_HZ = 38.13547087602444
        const val LOW_CUT_Q = 0.5003270373238773
        const val LOW_CUT_MIDDLE = -2.0
        const val DECIBELS = 20.0

        fun headShelf(rate: Int): Filter {
            val k = tan(PI * SHELF_HZ / rate)
            val high = 10.0.pow(SHELF_DB / DECIBELS)
            val band = high.pow(SHELF_MIDDLE)
            val a0 = 1 + k / SHELF_Q + k * k
            return Filter(
                (high + band * k / SHELF_Q + k * k) / a0,
                2 * (k * k - high) / a0,
                (high - band * k / SHELF_Q + k * k) / a0,
                2 * (k * k - 1) / a0,
                (1 - k / SHELF_Q + k * k) / a0,
            )
        }

        fun lowCut(rate: Int): Filter {
            val k = tan(PI * LOW_CUT_HZ / rate)
            val a0 = 1 + k / LOW_CUT_Q + k * k
            return Filter(1.0, LOW_CUT_MIDDLE, 1.0, 2 * (k * k - 1) / a0, (1 - k / LOW_CUT_Q + k * k) / a0)
        }
    }
}
