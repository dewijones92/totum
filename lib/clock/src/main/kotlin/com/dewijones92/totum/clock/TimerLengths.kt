package com.dewijones92.totum.clock

public object TimerLengths {
    public const val SECOND_MS: Long = 1_000
    public const val MINUTE_MS: Long = 60 * SECOND_MS
    public const val HOUR_MS: Long = 60 * MINUTE_MS
    public const val LONGEST_MS: Long = 24 * HOUR_MS
    public val QUICK_MINUTES: List<Int> = listOf(1, 3, 5, 10, 15, 20, 30, 60)

    private const val RECENT_KEPT = 4

    public fun allowed(lengthMs: Long): Boolean = lengthMs in SECOND_MS..LONGEST_MS

    public fun used(recent: List<Long>, lengthMs: Long): List<Long> =
        (listOf(lengthMs) + recent).distinct().take(RECENT_KEPT)

    public fun offered(recent: List<Long>): List<Long> =
        (recent + QUICK_MINUTES.map { it * MINUTE_MS }).distinct()
}

public data class TimeParts(val hours: Int, val minutes: Int, val seconds: Int) {

    public val totalMs: Long
        get() = hours * TimerLengths.HOUR_MS + minutes * TimerLengths.MINUTE_MS + seconds * TimerLengths.SECOND_MS

    public val allowed: Boolean get() = TimerLengths.allowed(totalMs)

    public fun stepped(part: TimePart, by: Int): TimeParts {
        val fullDayFits = copy(hours = 0).totalMs == 0L
        val values = if (part == TimePart.HOURS && !fullDayFits) part.last else part.last + 1
        return with(part, Math.floorMod(of(part) + by, values))
    }

    public fun with(part: TimePart, value: Int): TimeParts {
        val kept = value.coerceIn(0, part.last)
        val parts = when (part) {
            TimePart.HOURS -> copy(hours = kept)
            TimePart.MINUTES -> copy(minutes = kept)
            TimePart.SECONDS -> copy(seconds = kept)
        }
        return if (parts.totalMs > TimerLengths.LONGEST_MS) of(TimerLengths.LONGEST_MS) else parts
    }

    public fun of(part: TimePart): Int = when (part) {
        TimePart.HOURS -> hours
        TimePart.MINUTES -> minutes
        TimePart.SECONDS -> seconds
    }

    public companion object {
        private const val PER_MINUTE = 60
        private const val PER_HOUR = 3_600

        public fun of(lengthMs: Long): TimeParts {
            val seconds = ceilSeconds(lengthMs)
            return TimeParts(
                hours = (seconds / PER_HOUR).toInt(),
                minutes = (seconds % PER_HOUR / PER_MINUTE).toInt(),
                seconds = (seconds % PER_MINUTE).toInt(),
            )
        }
    }
}

public enum class TimePart(public val last: Int) { HOURS(LAST_HOUR), MINUTES(LAST_OF_SIXTY), SECONDS(LAST_OF_SIXTY) }

private const val LAST_HOUR = 24
private const val LAST_OF_SIXTY = 59

internal fun ceilSeconds(ms: Long): Long = (ms + TimerLengths.SECOND_MS - 1) / TimerLengths.SECOND_MS
