package com.dewijones92.totum.reminders.kit

import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class)
internal class DaysFrom(private val first: LocalDate) : SelectableDates {
    override fun isSelectableDate(utcTimeMillis: Long): Boolean = !dayAt(utcTimeMillis).isBefore(first)

    override fun isSelectableYear(year: Int): Boolean = year >= first.year
}

internal fun millisOf(day: LocalDate): Long = day.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()

internal fun dayAt(utcMillis: Long): LocalDate = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
