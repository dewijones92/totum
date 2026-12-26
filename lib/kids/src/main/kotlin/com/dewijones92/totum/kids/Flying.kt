@file:Suppress("MagicNumber")

package com.dewijones92.totum.kids

import kotlin.math.abs

public data class NoteCloud(val met: Float, val high: Float, val key: PianoKey)

public data class Flying(val clouds: List<NoteCloud>, val flown: Float = 0f, val touched: Set<Int> = emptySet()) {
    public val arrived: Boolean get() = flown >= 1f

    public fun ahead(): Float {
        val next = clouds.firstOrNull { it.met >= flown } ?: return MIDDLE
        val before = clouds.lastOrNull { it.met < flown } ?: NoteCloud(0f, MIDDLE, next.key)
        val share = (flown - before.met) / (next.met - before.met)
        return before.high + (next.high - before.high) * share * share * (3 - 2 * share)
    }

    public fun on(flown: Float, high: Float): Flying {
        val met = clouds.indices.filter { nth ->
            val cloud = clouds[nth]
            nth !in touched && cloud.met in this.flown..flown && abs(cloud.high - high) < REACH
        }
        return copy(flown = flown, touched = touched + met)
    }

    public companion object {
        public const val MIDDLE: Float = 0.5f
        private const val REACH = 0.24f
        private const val FIRST = 0.12f
        private const val LAST = 0.86f
        private const val LOWEST = 0.7f
        private const val HIGHEST = 0.24f

        public fun with(tune: Tune): Flying {
            val apart = (LAST - FIRST) / (tune.keys.size - 1).coerceAtLeast(1)
            return Flying(
                tune.keys.mapIndexed { nth, key ->
                    NoteCloud(FIRST + nth * apart, LOWEST + (HIGHEST - LOWEST) * key.high, key)
                },
            )
        }
    }
}
