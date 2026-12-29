package com.dewijones92.totum.parts

import android.content.Context
import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.dewijones92.totum.R
import com.dewijones92.totum.clock.ClockController
import com.dewijones92.totum.clock.ClockMemory
import com.dewijones92.totum.clock.Reading
import com.dewijones92.totum.clock.TimerState
import com.dewijones92.totum.clock.atTime
import com.dewijones92.totum.clock.endedWords
import com.dewijones92.totum.clock.lengthWords
import com.dewijones92.totum.clock.title
import com.dewijones92.totum.dailyalarms.DailyAlarmNotifications
import com.dewijones92.totum.dailyalarms.dayPhrase
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.longones.LongOnes
import com.dewijones92.totum.trip.TripMode
import com.dewijones92.totum.trip.TripStatus
import com.dewijones92.totum.ui.trip.tripLines

@Composable
internal fun newsOf(part: TotumPart, container: AppContainer): String? = when (part) {
    TotumPart.CLOCK -> clockNews(container.clock)
    TotumPart.ALARMS -> alarmNews(container)
    TotumPart.TRIP -> container.tripMode?.let { tripNews(it) }
    TotumPart.LONG_ONES -> container.longOnes?.let { longOnesNews(it) }
    TotumPart.NEW_FROM_PHONES -> newFromPhonesNews(container)
    else -> null
}

@Composable
private fun clockNews(clock: ClockController): String? {
    val memory by clock.view.collectAsStateWithLifecycle()
    return LocalContext.current.clockWords(LocalResources.current, memory, clock.now())
}

internal fun Context.clockWords(resources: Resources, memory: ClockMemory, now: Reading): String? {
    memory.soonest(now)?.let {
        val at = atTime(now.wallMs + it.leftMs(now))
        return resources.getString(R.string.clock_tile_next, resources.title(it.face, it.lengthMs), at)
    }
    val last = memory.timers.lastOrNull() ?: return null
    val state = last.state
    val words = if (state is TimerState.Ended) {
        endedWords(state)
    } else {
        resources.getString(R.string.clock_paused_left, resources.lengthWords(last.leftMs(now)))
    }
    return "${resources.title(last.face, last.lengthMs)} · $words"
}

@Composable
private fun alarmNews(container: AppContainer): String {
    val view by container.dailyAlarms.view.collectAsStateWithLifecycle()
    val next = remember(view) { container.dailyAlarms.board().nextToRing }
        ?: return stringResource(R.string.alarms_tile_none)
    val day = LocalResources.current.dayPhrase(next.date, container.dailyAlarms.localNow().toLocalDate())
    return stringResource(R.string.alarms_tile_next, DailyAlarmNotifications.hhmm(next.time), "$day · ${next.label}")
}

@Composable
private fun tripNews(trip: TripMode): String? {
    val status by trip.status.collectAsStateWithLifecycle()
    return if (status == TripStatus.Off) null else tripLines(status).joinToString("\n")
}

@Composable
private fun longOnesNews(longOnes: LongOnes): String? {
    val state by longOnes.state.collectAsStateWithLifecycle()
    val ready = state.items?.size?.takeIf { it > 0 } ?: return null
    return pluralStringResource(R.plurals.longones_tile_ready, ready, ready)
}

@Composable
private fun newFromPhonesNews(container: AppContainer): String? {
    val hub = container.phoneInbox ?: return null
    val waiting by hub.received.entries.collectAsStateWithLifecycle()
    if (waiting.isEmpty()) return null
    return pluralStringResource(R.plurals.inbox_tile_ready, waiting.size, waiting.size)
}
