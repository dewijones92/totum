package com.dewijones92.totum.ui.common

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalResources
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

@Composable
internal fun clockTime(epochMs: Long): String = clockTime(LocalResources.current, epochMs)

internal fun clockTime(resources: Resources, epochMs: Long): String =
    clockTime(resources.configuration.locales[0], epochMs)

internal fun clockTime(locale: Locale, epochMs: Long, zone: TimeZone = TimeZone.getDefault()): String =
    DateFormat.getTimeInstance(DateFormat.SHORT, locale).apply { timeZone = zone }.format(Date(epochMs))
