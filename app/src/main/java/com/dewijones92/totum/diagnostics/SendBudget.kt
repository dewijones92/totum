package com.dewijones92.totum.diagnostics

import java.time.Duration

public fun interface SendBudget {
    public fun forBytes(bytes: Long): Duration

    public companion object {
        public val DEFAULT: SendBudget = SendBudget { bytes ->
            val seconds = BASE_SECONDS + bytes / SLOWEST_BYTES_PER_SECOND
            Duration.ofSeconds(seconds.coerceIn(MIN_SECONDS, MAX_SECONDS))
        }

        internal const val BASE_SECONDS = 30L
        internal const val SLOWEST_BYTES_PER_SECOND = 4L * 1024
        internal const val MIN_SECONDS = 45L
        internal const val MAX_SECONDS = 360L
    }
}
