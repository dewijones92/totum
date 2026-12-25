package com.dewijones92.totum.exsurge

import android.content.Context
import com.dewijones92.totum.TotumApplication
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackInterruption
import com.dewijones92.totum.stats.StatEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

fun exsurgeController(
    context: Context,
    playback: PlaybackController,
    scope: CoroutineScope,
    alarmRinging: () -> Boolean = { (context.applicationContext as TotumApplication).container.dailyAlarms.ringingNow },
    record: (StatEvent) -> Unit = {},
    exemptBecause: () -> String? = { null },
): ExsurgeController {
    val interruption by lazy {
        PlaybackInterruption(playback, ExsurgeController.TAG, exemptBecause).also { interruption ->
            scope.launch { playback.state.collect(interruption::observe) }
        }
    }
    return ExsurgeController(
        store = SharedPrefsExsurgeStore(context),
        ports = AndroidExsurgePorts(context, { playback }, alarmRinging, { summoning(context) }) { interruption },
        sensorStepsAvailable = { ExsurgeBannerService.countingSteps },
        record = record,
    )
}

private fun summoning(context: Context): Boolean =
    (context.applicationContext as TotumApplication).container.exsurge.view.value.memory.state is ExsurgeState.Summoned
