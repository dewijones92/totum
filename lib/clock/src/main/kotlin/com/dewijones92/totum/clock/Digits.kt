package com.dewijones92.totum.clock

public fun countdownDigits(leftMs: Long): String = clockDigits(ceilSeconds(leftMs))

public fun countUpDigits(ranMs: Long): String = clockDigits(ranMs / TimerLengths.SECOND_MS)

public fun stopwatchDigits(ranMs: Long): String =
    "${clockDigits(ranMs / TimerLengths.SECOND_MS)}.${ranMs % TimerLengths.SECOND_MS / TENTH_MS}"

public fun lapsAsText(stopwatch: Stopwatch, now: Reading): String =
    (
        stopwatch.laps.map { "${it.number}. ${stopwatchDigits(it.lengthMs)} (${stopwatchDigits(it.endMs)})" } +
            "= ${stopwatchDigits(stopwatch.ranMs(now))}"
        ).joinToString("\n")

private fun clockDigits(seconds: Long): String {
    val hours = seconds / PER_HOUR
    val minutes = seconds % PER_HOUR / PER_MINUTE
    val rest = (seconds % PER_MINUTE).twoDigits()
    return if (hours > 0) "$hours:${minutes.twoDigits()}:$rest" else "$minutes:$rest"
}

private fun Long.twoDigits(): String = toString().padStart(2, '0')

private const val TENTH_MS = 100L
private const val PER_MINUTE = 60L
private const val PER_HOUR = 3_600L
