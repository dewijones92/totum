package com.dewijones92.totum.browser

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit

public object EngineAge {
    public const val SAYS_SO_AFTER_DAYS: Long = 30

    private const val DATE_DIGITS = 8

    public fun daysOld(engineVersion: String, today: LocalDate): Long? = try {
        val built = LocalDate.parse(
            engineVersion.substringAfterLast('.').take(DATE_DIGITS),
            DateTimeFormatter.BASIC_ISO_DATE,
        )
        ChronoUnit.DAYS.between(built, today).coerceAtLeast(0)
    } catch (_: DateTimeParseException) {
        null
    }

    public fun isOld(engineVersion: String, today: LocalDate): Boolean =
        (daysOld(engineVersion, today) ?: 0) > SAYS_SO_AFTER_DAYS
}
