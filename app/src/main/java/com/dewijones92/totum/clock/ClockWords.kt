package com.dewijones92.totum.clock

import android.content.Context
import android.content.res.Resources
import android.text.format.DateFormat
import com.dewijones92.totum.R
import com.dewijones92.totum.jobs.agoOf
import com.dewijones92.totum.jobs.agoText
import java.util.Date

internal fun Resources.lengthWords(lengthMs: Long): String {
    val parts = TimeParts.of(lengthMs)
    return listOfNotNull(
        parts.hours.takeIf { it > 0 }?.let { getString(R.string.clock_hours_short, it) },
        parts.minutes.takeIf { it > 0 }?.let { getString(R.string.clock_minutes_short, it) },
        parts.seconds.takeIf { it > 0 }?.let { getString(R.string.clock_seconds_short, it) },
    ).joinToString(" ").ifEmpty { getString(R.string.clock_seconds_short, 0) }
}

internal fun Resources.title(face: Face, lengthMs: Long): String =
    "${face.emoji} ${face.name.ifEmpty { lengthWords(lengthMs) }}"

internal fun Context.atTime(wallMs: Long): String = DateFormat.getTimeFormat(this).format(Date(wallMs))

internal fun Context.pausedWords(timer: ClockTimer, now: Reading): String {
    val goesOnIn = timer.goesOnInMs(now)
    val already = timer.pausedForMs(now)
    return when {
        goesOnIn != null -> getString(R.string.clock_goes_on_in, countdownDigits(goesOnIn))
        already != null -> getString(R.string.clock_paused_for, countUpDigits(already))
        else -> getString(R.string.clock_paused)
    }
}

internal fun Context.endWords(timer: ClockTimer, now: Reading): String {
    val at = atTime(timer.endsAtWallMs(now))
    val waits = timer.goesOnInMs(now) != null
    return when {
        timer.running -> getString(R.string.clock_ends_at, at)
        waits -> getString(R.string.clock_paused_so_far, countUpDigits(timer.pausedForMs(now) ?: 0), at)
        else -> getString(R.string.clock_ends_if_it_goes_on, at)
    }
}

internal fun Context.standsWords(timer: ClockTimer, now: Reading): List<String> {
    val end = timer.state as? TimerState.Ended
    return listOfNotNull(
        end?.let { agoWords(it.sinceMs(now)) },
        pausedWords(timer, now).takeIf { timer.state is TimerState.Paused },
        endWords(timer, now).takeIf { end == null },
    )
}

internal fun Context.agoWords(sinceMs: Long): String = getString(R.string.clock_was_ago, agoText(agoOf(0, sinceMs)))

internal fun Context.endedWords(end: TimerState.Ended): String = when (end.how) {
    EndedHow.ON_TIME -> getString(R.string.clock_time_is_up)
    EndedHow.LATE -> getString(R.string.clock_ended_at, atTime(end.dueWallMs))
    EndedHow.EARLY -> getString(R.string.clock_finished_early, resources.lengthWords(end.spareMs))
    EndedHow.PHONE_WAS_OFF -> getString(R.string.clock_ended_while_off, atTime(end.dueWallMs))
}

internal const val SIGN_VOLUME_PERCENT = 60
