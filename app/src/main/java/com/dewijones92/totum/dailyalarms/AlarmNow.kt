package com.dewijones92.totum.dailyalarms

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.delay
import java.time.LocalDateTime
import java.time.LocalTime

internal fun LocalTime.isStillToCome(now: LocalDateTime): Boolean = isAfter(now.toLocalTime())

@Composable
internal fun rememberAlarmNow(alarms: DailyAlarmController): State<LocalDateTime> = rememberAlarmNow(alarms::localNow)

@Composable
internal fun rememberAlarmNow(clock: () -> LocalDateTime): State<LocalDateTime> {
    val latest by rememberUpdatedState(clock)
    return produceState(clock()) {
        while (true) {
            delay(NOW_REFRESH_MS)
            value = latest()
        }
    }
}

private const val NOW_REFRESH_MS = 30_000L
