@file:UseSerializers(DayOfWeekSerializer::class)

package com.dewijones92.totum.reminders

import kotlinx.serialization.Serializable
import kotlinx.serialization.UseSerializers
import kotlinx.serialization.json.Json
import java.time.DayOfWeek
import java.time.Instant
import java.time.ZoneId

@Serializable
public data class BedtimeSettings(
    val enabled: Boolean = false,
    val nights: Set<DayOfWeek> = DayOfWeek.entries.toSet(),
    val startMinuteOfDay: Int = DEFAULT_START,
    val wakeMinuteOfDay: Int = DEFAULT_WAKE,
    val fadeSeconds: Int = DEFAULT_FADE_SECONDS,
) {
    public fun validated(): BedtimeSettings = copy(
        startMinuteOfDay = startMinuteOfDay.coerceIn(0, DayHours.MINUTES_PER_DAY - 1),
        wakeMinuteOfDay = wakeMinuteOfDay.coerceIn(0, DayHours.MINUTES_PER_DAY - 1),
        fadeSeconds = fadeSeconds.coerceIn(0, MAX_FADE_SECONDS),
    )

    private val windows: List<WeeklyWindow>
        get() = when {
            nights.isEmpty() || startMinuteOfDay == wakeMinuteOfDay -> emptyList()
            startMinuteOfDay < wakeMinuteOfDay -> listOf(
                WeeklyWindow.uniform(nights, startMinuteOfDay, wakeMinuteOfDay)
            )
            else -> listOf(
                WeeklyWindow.uniform(nights, startMinuteOfDay, DayHours.MINUTES_PER_DAY),
                WeeklyWindow.uniform(nights.map { it.plus(1) }.toSet(), 0, wakeMinuteOfDay),
            )
        }

    public fun isBedtime(at: Instant, zone: ZoneId): Boolean = windows.any { it.isInside(at, zone) }

    public fun nextStart(after: Instant, zone: ZoneId): Instant? = windows.firstOrNull()?.nextStart(after, zone)

    public fun runEnd(at: Instant, zone: ZoneId): Instant? {
        if (!isBedtime(at, zone)) return null
        var end = at
        var hops = 0
        while (hops < MAX_HOPS) {
            val inside = windows.filter { it.isInside(end, zone) }
            if (inside.isEmpty()) break
            end = inside.maxOf { it.endAfter(end, zone) }
            hops++
        }
        return end
    }

    /** The night that [at] falls in, or null outside bedtime. */
    public fun nightAt(at: Instant, zone: ZoneId): BedtimeNight? {
        val end = runEnd(at, zone) ?: return null
        val local = at.atZone(zone).toLocalDateTime()
        val minute = local.hour * DayHours.MINUTES_PER_HOUR + local.minute
        val sinceTheEveningBefore = startMinuteOfDay > wakeMinuteOfDay && minute < wakeMinuteOfDay
        val evening = local.toLocalDate().minusDays(if (sinceTheEveningBefore) 1 else 0)
        val start = evening.atTime(WeeklyWindow.timeOf(startMinuteOfDay)).atZone(zone).toInstant()
        return BedtimeNight(minOf(start, at), end)
    }

    public fun decide(now: Instant, zone: ZoneId, context: BedtimeContext): BedtimeDecision {
        val night = nightAt(now, zone)
        return when {
            !enabled -> BedtimeDecision.Skip("bedtime is switched off")
            night == null -> BedtimeDecision.Skip(
                "outside bedtime hours (${hhmm(startMinuteOfDay)} to ${hhmm(wakeMinuteOfDay)})"
            )
            context.timerArmed -> BedtimeDecision.Skip("a sleep timer is already armed")
            context.kidLocked -> BedtimeDecision.Skip("the kid lock is on")
            context.live -> BedtimeDecision.Skip("a live stream never ends")
            context.hasDeclined(night) -> BedtimeDecision.Skip("the timer was turned off for tonight")
            else -> BedtimeDecision.Arm(night)
        }
    }

    public fun status(now: Instant, zone: ZoneId, context: BedtimeContext): BedtimeStatus {
        val night = nightAt(now, zone)
        return when {
            !enabled -> BedtimeStatus.Off
            nights.isEmpty() -> BedtimeStatus.NoNights
            startMinuteOfDay == wakeMinuteOfDay -> BedtimeStatus.NoHours
            night != null -> BedtimeStatus.Tonight(night.end, context.timerArmed, context.hasDeclined(night))
            else -> nextStart(now, zone)?.let(BedtimeStatus::Upcoming) ?: BedtimeStatus.Off
        }
    }

    public companion object {
        public const val DEFAULT_START: Int = 22 * DayHours.MINUTES_PER_HOUR
        public const val DEFAULT_WAKE: Int = 6 * DayHours.MINUTES_PER_HOUR
        public const val DEFAULT_FADE_SECONDS: Int = 20
        public const val MAX_FADE_SECONDS: Int = 120
        public const val FADE_STEP_SECONDS: Int = 5
        private const val MAX_HOPS = 4

        private fun hhmm(minuteOfDay: Int): String =
            "%02d:%02d".format(minuteOfDay / DayHours.MINUTES_PER_HOUR, minuteOfDay % DayHours.MINUTES_PER_HOUR)
    }
}

public data class BedtimeNight(val start: Instant, val end: Instant) {
    /**
     * New hours move a night's start or end, and it is still the same night while the two overlap. The night after
     * starts once this one has ended, so it never does.
     */
    public fun isTheSameNightAs(other: BedtimeNight): Boolean = start < other.end && other.start < end

    public fun encode(): String = "$start$SEPARATOR$end"

    public companion object {
        private const val SEPARATOR = "/"
        private const val LAST_MINUTE_SECONDS = 60L

        /** Before 2026-12-25 only the end was kept: its last minute stands for that night. */
        public fun decode(text: String): BedtimeNight {
            val parts = text.split(SEPARATOR).map(Instant::parse)
            val end = parts.last()
            return BedtimeNight(if (parts.size > 1) parts.first() else end.minusSeconds(LAST_MINUTE_SECONDS), end)
        }
    }
}

public data class BedtimeContext(
    val timerArmed: Boolean,
    val kidLocked: Boolean,
    val live: Boolean,
    val declined: BedtimeNight?,
) {
    internal fun hasDeclined(night: BedtimeNight): Boolean = declined?.isTheSameNightAs(night) == true
}

public sealed interface BedtimeDecision {
    public data class Arm(val night: BedtimeNight) : BedtimeDecision

    public data class Skip(val why: String) : BedtimeDecision
}

public sealed interface BedtimeStatus {
    public data object Off : BedtimeStatus

    /** Switched on, but no night is chosen, so it never begins. */
    public data object NoNights : BedtimeStatus

    /** Switched on, but it ends at the minute it starts, so it never begins. */
    public data object NoHours : BedtimeStatus

    public data class Upcoming(val at: Instant) : BedtimeStatus

    public data class Tonight(val until: Instant, val armed: Boolean, val declined: Boolean) : BedtimeStatus
}

public object BedtimeCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    public fun encode(settings: BedtimeSettings): String = json.encodeToString(BedtimeSettings.serializer(), settings)

    public fun decode(text: String): BedtimeSettings =
        json.decodeFromString(BedtimeSettings.serializer(), text).validated()
}
