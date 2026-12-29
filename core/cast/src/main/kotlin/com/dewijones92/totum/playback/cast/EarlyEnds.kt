package com.dewijones92.totum.playback.cast

import kotlin.math.abs

public class EarlyEnds {
    private var atUs: Long? = null
    private var firstMs = 0L
    private var times = 0

    @Synchronized
    public fun seen(atUs: Long, nowMs: Long) {
        val first = this.atUs
        if (first == null || abs(first - atUs) >= SAME_PLACE_US) {
            this.atUs = atUs
            firstMs = nowMs
            times = 0
        }
        times++
    }

    @Synchronized
    public fun trusted(nowMs: Long): Long? = atUs?.takeIf { times >= TIMES && nowMs - firstMs >= OVER_MS }

    public val describe: String
        @Synchronized get() = atUs?.let { "${it / MICROS_PER_MS}ms seen $times time(s)" } ?: "none"

    public companion object {
        /** Whether an end at [atUs] comes too soon to be believed: an extractor turns a failed read into an end. */
        public fun isTooSoon(atUs: Long, durationUs: Long, trustedUs: Long?): Boolean {
            val slack = maxOf(LEAST_US, durationUs / FRACTION)
            val isEarly = durationUs > 0 && atUs < durationUs - slack
            return isEarly && (trustedUs == null || abs(trustedUs - atUs) >= SAME_PLACE_US)
        }

        private const val SAME_PLACE_US = 2_000_000L
        private const val TIMES = 3
        private const val OVER_MS = 30_000L
        private const val MICROS_PER_MS = 1000L
        private const val LEAST_US = 3_000_000L
        private const val FRACTION = 50
    }
}
