package com.dewijones92.totum.clock

import android.content.Context
import android.content.res.Resources
import android.text.format.DateFormat
import com.dewijones92.totum.R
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

internal fun Context.endedWords(end: TimerState.Ended): String = when (end.how) {
    EndedHow.ON_TIME -> getString(R.string.clock_time_is_up)
    EndedHow.LATE -> getString(R.string.clock_ended_at, atTime(end.dueWallMs))
    EndedHow.PHONE_WAS_OFF -> getString(R.string.clock_ended_while_off, atTime(end.dueWallMs))
}
