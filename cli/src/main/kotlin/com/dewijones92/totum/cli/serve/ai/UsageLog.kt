package com.dewijones92.totum.cli.serve.ai

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.AskJson
import kotlinx.serialization.Serializable
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

@Serializable
data class DayUsage(
    val day: String,
    val calls: Int,
    val failures: Int,
    val byCaller: Map<String, Int>,
    val inputTokens: Long,
    val outputTokens: Long,
    val costUsd: Double,
    val medianMs: Long,
)

@Serializable
data class UsageSummary(
    val days: List<DayUsage>,
    val last: List<UsageRecord>,
    val failures: List<UsageRecord> = emptyList()
)

internal class DayTally(val calls: Int, val failures: Int)

internal class UsageLog(
    private val file: File,
    private val zone: ZoneId = ZoneId.of("Europe/London"),
    private val readLines: (File) -> List<String> = { it.readLines() },
) {
    private class Tally(val day: LocalDate, val calls: Int, val failures: Int, val fileBytes: Long)

    private var tally: Tally? = null

    @Synchronized
    fun record(entry: UsageRecord) {
        runCatching {
            file.parentFile?.mkdirs()
            val before = file.length()
            file.appendText(AskJson.encodeToString(UsageRecord.serializer(), entry) + "\n")
            tally = tally?.takeIf { it.fileBytes == before }?.plus(entry)
        }.onFailure {
            tally = null
            Diag.warn("ai", "usage not recorded", it)
        }
    }

    /**
     * How today is going, for the health answer every phone's poll ends in. The log is read whole once a day and once
     * per start; after that each [record] adds itself. A file whose size is not the one we left was changed by somebody
     * else, and is read again.
     */
    @Synchronized
    fun today(nowMs: Long): DayTally {
        val day = dayOf(nowMs)
        val known = tally?.takeIf { it.day == day && it.fileBytes == file.length() } ?: countOf(day).also { tally = it }
        return DayTally(known.calls, known.failures)
    }

    private fun countOf(day: LocalDate): Tally {
        val bytes = file.length()
        val records = read()
        val ofDay = records.filter { dayOf(it.atMs) == day }
        Diag.log("ai", "🧮 usage log read whole for $day: ${ofDay.size} of ${records.size} call(s) are that day's")
        return Tally(day, ofDay.size, ofDay.count { !it.ok }, bytes)
    }

    private fun Tally.plus(entry: UsageRecord): Tally {
        val counts = dayOf(entry.atMs) == day
        return Tally(
            day,
            calls = if (counts) calls + 1 else calls,
            failures = if (counts && !entry.ok) failures + 1 else failures,
            fileBytes = file.length(),
        )
    }

    private fun dayOf(atMs: Long): LocalDate = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate()

    fun read(): List<UsageRecord> = if (!file.exists()) {
        emptyList()
    } else {
        readLines(file).mapNotNull { line ->
            runCatching { AskJson.decodeFromString(UsageRecord.serializer(), line) }.getOrNull()
        }
    }

    fun summary(days: Int, nowMs: Long): UsageSummary = summarise(read(), days, nowMs, zone)
}

internal fun summarise(records: List<UsageRecord>, days: Int, nowMs: Long, zone: ZoneId): UsageSummary {
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val byDay = records.groupBy { Instant.ofEpochMilli(it.atMs).atZone(zone).toLocalDate() }
    val shown = (days - 1 downTo 0).map {
        today.minusDays(
            it.toLong()
        )
    }.map { day -> dayUsage(day, byDay[day].orEmpty()) }
    val newest = records.sortedByDescending { it.atMs }
    return UsageSummary(shown, newest.take(LAST_SHOWN), newest.filter { !it.ok }.take(LAST_SHOWN))
}

private fun dayUsage(day: LocalDate, records: List<UsageRecord>): DayUsage {
    val times = records.map { it.tookMs }.sorted()
    return DayUsage(
        day = day.toString(),
        calls = records.size,
        failures = records.count { !it.ok },
        byCaller = records.groupingBy { it.caller }.eachCount().toSortedMap(),
        inputTokens = records.sumOf { it.inputTokens ?: 0 },
        outputTokens = records.sumOf { it.outputTokens ?: 0 },
        costUsd = records.sumOf { it.costUsd ?: 0.0 },
        medianMs = times.getOrElse(times.size / 2) { 0 },
    )
}

private const val LAST_SHOWN = 20
