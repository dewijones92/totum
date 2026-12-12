package com.dewijones92.totum.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

public data class TargetMinutes(val target: String, val targetKind: String, val todayMs: Long, val weekMs: Long)

public fun targetTime(events: List<StatEvent>, today: LocalDate, zone: ZoneId): List<TargetMinutes> {
    val weekStart = today.minusDays(DAYS_IN_WEEK - 1)
    val inWeek = events.filterIsInstance<StatEvent.TargetTime>().filter {
        val day = Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate()
        !day.isBefore(weekStart) && !day.isAfter(today)
    }
    return inWeek.groupBy { it.target to it.targetKind }
        .map { (key, group) ->
            val todayMs = group
                .filter { Instant.ofEpochMilli(it.at).atZone(zone).toLocalDate() == today }
                .sumOf { it.playedMs }
            TargetMinutes(key.first, key.second, todayMs, group.sumOf { it.playedMs })
        }
        .filter { it.weekMs > 0 }
        .sortedWith(compareByDescending<TargetMinutes> { it.weekMs }.thenBy { it.target })
}
