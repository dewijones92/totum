package com.dewijones92.totum.dailyalarms

import android.content.Context
import com.dewijones92.totum.askAgainWhenAScreenShows
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackInterruption
import com.dewijones92.totum.stats.StatEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

fun dailyAlarmController(
    context: Context,
    playback: PlaybackController,
    scope: CoroutineScope,
    screenShown: StateFlow<Boolean>,
    record: (StatEvent) -> Unit = {},
    workApps: () -> WorkAppsStatus? = { null },
    onTick: (String) -> Unit = {},
    exemptBecause: () -> String? = { null },
): DailyAlarmController {
    val interruption by lazy {
        PlaybackInterruption(playback, DailyAlarmController.TAG, exemptBecause).also { interruption ->
            scope.launch { playback.state.collect(interruption::observe) }
        }
    }
    Diag.log(DailyAlarmController.TAG, "dewidebug dailyalarm controller created")
    return DailyAlarmController(
        SharedPrefsDailyAlarmStore(context),
        AndroidDailyAlarmPorts(context) { interruption },
        record = record,
        seeds = listOf(DailyAlarm.FRIDGE),
        workApps = workApps,
        onTick = onTick,
    ).also { alarms ->
        scope.launch {
            askAgainWhenAScreenShows(
                screenShown,
                DailyAlarmController.TAG,
                "pinning the alarm board",
                refused = { AlarmBoardService.refused },
                ask = { AlarmBoardService.reconcile(context, alarms.board()) },
            )
        }
    }
}
