package com.dewijones92.totum.dailyalarms

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.LocalTime

internal fun LocalTime.isStillToCome(now: LocalDateTime): Boolean = isAfter(now.toLocalTime())

@Composable
internal fun rememberAlarmNow(alarms: DailyAlarmController): State<LocalDateTime> =
    produceState(alarms.localNow(), alarms) {
        while (true) {
            delay(NOW_REFRESH_MS)
            value = alarms.localNow()
        }
    }

private const val NOW_REFRESH_MS = 30_000L
