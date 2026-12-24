package com.dewijones92.totum.ui.stats

import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun spokenBarName(key: String, locale: Locale): String {
    val parts = key.split('-')
    return when (parts.size) {
        HOUR_KEY_PARTS -> spokenHour(parts.last().toInt())
        DAY_KEY_PARTS -> LocalDate.parse(key).format(DateTimeFormatter.ofPattern("EEEE d MMMM", locale))
        else -> YearMonth.parse(key).format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))
    }
}

internal fun spokenHour(hour: Int): String = LocalTime.of(hour, 0).toString()

internal fun busiestHour(hours: List<Long>): Int? = hours.indices.filter { hours[it] > 0 }.maxByOrNull { hours[it] }

private const val HOUR_KEY_PARTS = 4
private const val DAY_KEY_PARTS = 3
