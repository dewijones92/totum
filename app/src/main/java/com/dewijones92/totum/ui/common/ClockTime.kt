package com.dewijones92.totum.ui.common

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import java.text.DateFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import android.text.format.DateFormat as AndroidDateFormat

@Composable
internal fun clockTime(epochMs: Long): String = clockTime(LocalResources.current, epochMs)

internal fun clockTime(resources: Resources, epochMs: Long): String =
    clockTime(resources.configuration.locales[0], epochMs)

internal fun clockTime(locale: Locale, epochMs: Long, zone: TimeZone = TimeZone.getDefault()): String =
    DateFormat.getTimeInstance(DateFormat.SHORT, locale).apply { timeZone = zone }.format(Date(epochMs))

@Composable
internal fun localDateAndTime(instant: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = remember(context) { AndroidDateFormat.is24HourFormat(context) }
    return remember(instant, locale, zone, is24Hour) {
        localDateAndTime(instant, locale, zone, is24Hour)
    }
}

internal fun localDateAndTime(
    instant: Instant,
    locale: Locale,
    zone: ZoneId = ZoneId.systemDefault(),
    is24Hour: Boolean? = null,
): String {
    val zoned = instant.atZone(zone)
    val date = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(zoned)
    val time = when (is24Hour) {
        true -> DateTimeFormatter.ofPattern("HH:mm", locale).format(zoned)
        false -> DateTimeFormatter.ofPattern("h:mm a", locale).format(zoned)
        null -> clockTime(locale, instant.toEpochMilli(), TimeZone.getTimeZone(zone))
    }
    return "$date, $time"
}
