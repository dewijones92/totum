package com.dewijones92.totum.stats

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

public data class DayQuality(
    val day: LocalDate,
    val plays: Int,
    val neverStarted: Int,
    val stalls: Int,
    val bufferingMs: Long,
    val medianStartMs: Long?,
    val atOrAboveRemembered: Int,
    val withBothHeights: Int,
    val weakMs: Long,
)

public fun playQuality(events: List<StatEvent>, today: LocalDate, days: Int, zone: ZoneId): List<DayQuality> {
    val first = today.minusDays(days - 1L)
    val plays = events.filterIsInstance<StatEvent.PlayQuality>().groupBy { it.day(zone) }
    val weak = weakMsByDay(events.filterIsInstance<StatEvent.LinkWeak>(), zone)
    return generateSequence(today) { it.minusDays(1) }
        .takeWhile { !it.isBefore(first) }
        .mapNotNull { day -> dayQuality(day, plays[day].orEmpty(), weak[day] ?: 0L) }
        .toList()
}

private fun dayQuality(day: LocalDate, plays: List<StatEvent.PlayQuality>, weakMs: Long): DayQuality? {
    if (plays.isEmpty() && weakMs == 0L) return null
    val judged = plays.filter { it.playedHeight != null && it.rememberedHeight != null }
    return DayQuality(
        day = day,
        plays = plays.size,
        neverStarted = plays.count { it.startMs == null },
        stalls = plays.sumOf { it.stalls },
        bufferingMs = plays.sumOf { it.bufferingMs },
        medianStartMs = median(plays.mapNotNull { it.startMs }),
        atOrAboveRemembered = judged.count { it.playedHeight!! >= it.rememberedHeight!! },
        withBothHeights = judged.size,
        weakMs = weakMs,
    )
}

internal fun median(values: List<Long>): Long? {
    if (values.isEmpty()) return null
    val sorted = values.sorted()
    val middle = sorted.size / 2
    return if (sorted.size % 2 == 1) sorted[middle] else (sorted[middle - 1] + sorted[middle]) / 2
}

private fun weakMsByDay(spans: List<StatEvent.LinkWeak>, zone: ZoneId): Map<LocalDate, Long> {
    val perDay = mutableMapOf<LocalDate, Long>()
    spans.forEach { span ->
        var from = Instant.ofEpochMilli(span.at).atZone(zone)
        val end = Instant.ofEpochMilli(span.at + span.durationMs).atZone(zone)
        while (from.isBefore(end)) {
            val midnight = from.toLocalDate().plusDays(1).atStartOfDay(zone)
            val stop = if (midnight.isBefore(end)) midnight else end
            val ms = stop.toInstant().toEpochMilli() - from.toInstant().toEpochMilli()
            perDay.merge(from.toLocalDate(), ms, Long::plus)
            from = stop
        }
    }
    return perDay
}

private fun StatEvent.day(zone: ZoneId): LocalDate = Instant.ofEpochMilli(at).atZone(zone).toLocalDate()
