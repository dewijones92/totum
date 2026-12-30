package com.dewijones92.totum.clock

import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime

public data class UntilATime(val lengthMs: Long, val tomorrow: Boolean) {

    public companion object {
        public fun next(at: LocalTime, now: ZonedDateTime): UntilATime {
            fun on(day: Long) = now.toLocalDate().plusDays(day).atTime(at).atZone(now.zone)
            val ends = sequenceOf(on(0), on(0).withLaterOffsetAtOverlap(), on(1)).first { it.isAfter(now) }
            return UntilATime(Duration.between(now, ends).toMillis(), ends.toLocalDate() != now.toLocalDate())
        }
    }
}
