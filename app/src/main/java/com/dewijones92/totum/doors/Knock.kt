package com.dewijones92.totum.doors

import android.app.SearchManager
import android.content.Intent
import android.provider.AlarmClock
import androidx.annotation.StringRes
import com.dewijones92.totum.R
import com.dewijones92.totum.clock.TimerLengths
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.sharedWatchUrl
import java.time.DayOfWeek
import java.time.LocalTime
import java.util.Calendar

sealed interface Knock {
    data class StartTimer(val lengthMs: Long, val name: String, val quietly: Boolean) : Knock

    data class FillTimer(val lengthMs: Long?, val name: String) : Knock

    data object QuietTimers : Knock

    data object ShowTimers : Knock

    data class FillAlarm(val at: LocalTime?, val days: Set<DayOfWeek>, val name: String) : Knock

    data object ShowAlarms : Knock

    data class PlayFromSearch(val words: String) : Knock

    data object Play : Knock

    data object Pause : Knock

    data object Next : Knock

    data class SleepIn(val minutes: Int) : Knock

    data class AddToQueue(val video: HttpUrl) : Knock

    data class Download(val video: HttpUrl) : Knock
}

enum class Wrong(@StringRes val words: Int) : Refusal {
    LENGTH(R.string.door_wrong_length),
    TIME(R.string.door_wrong_time),
    MINUTES(R.string.door_wrong_minutes),
    LINK(R.string.door_wrong_link),
}

sealed interface Read {
    data class Understood(val knock: Knock) : Read

    data class NotUnderstood(val wrong: Wrong) : Read

    data object Elsewhere : Read
}

internal fun readSearch(letter: Letter): Read =
    Read.Understood(Knock.PlayFromSearch(letter.text(SearchManager.QUERY).oneLine(LONGEST_SEARCH)))

internal fun readSleep(letter: Letter): Read = letter.number(MINUTES)?.takeIf { it in SLEEP_MINUTES }
    ?.let { Read.Understood(Knock.SleepIn(it.toInt())) } ?: Read.NotUnderstood(Wrong.MINUTES)

internal fun readTimer(letter: Letter): Read {
    val name = letter.text(AlarmClock.EXTRA_MESSAGE).oneLine(LONGEST_NAME)
    if (!letter.has(AlarmClock.EXTRA_LENGTH)) return Read.Understood(Knock.FillTimer(null, name))
    val lengthMs = letter.number(AlarmClock.EXTRA_LENGTH)?.takeIf { it in TIMER_SECONDS }
        ?.let { it * TimerLengths.SECOND_MS } ?: return Read.NotUnderstood(Wrong.LENGTH)
    return Read.Understood(Knock.StartTimer(lengthMs, name, letter.flag(AlarmClock.EXTRA_SKIP_UI)))
}

internal fun readTimerLink(letter: Letter): Read {
    val name = letter.text(NAME).oneLine(LONGEST_NAME)
    val length = letter.text(LENGTH) ?: return Read.Understood(Knock.FillTimer(null, name))
    val seconds = secondsIn(length)?.takeIf { it in TIMER_SECONDS } ?: return Read.NotUnderstood(Wrong.LENGTH)
    return Read.Understood(Knock.FillTimer(seconds * TimerLengths.SECOND_MS, name))
}

internal fun secondsIn(words: String): Long? {
    val parts = LENGTH_WORDS.matchEntire(words.trim().lowercase())?.groupValues?.drop(1) ?: return null
    if (parts.all { it.isEmpty() }) return null
    val (hours, minutes, seconds) = parts.map { it.toLongOrNull() ?: 0 }
    return (hours * MINUTES_AN_HOUR + minutes) * SECONDS_A_MINUTE + seconds
}

internal fun readAlarm(letter: Letter): Read {
    val name = letter.text(AlarmClock.EXTRA_MESSAGE).oneLine(LONGEST_NAME)
    val days = letter.numbers(AlarmClock.EXTRA_DAYS).mapNotNull(::dayOf).toSet()
    if (!letter.has(AlarmClock.EXTRA_HOUR)) return Read.Understood(Knock.FillAlarm(null, days, name))
    val hour = letter.number(AlarmClock.EXTRA_HOUR)?.takeIf { it in HOURS }
    val minutes = if (letter.has(AlarmClock.EXTRA_MINUTES)) letter.number(AlarmClock.EXTRA_MINUTES) else 0
    if (hour == null || minutes == null || minutes !in MINUTES_OF_AN_HOUR) return Read.NotUnderstood(Wrong.TIME)
    return Read.Understood(Knock.FillAlarm(LocalTime.of(hour.toInt(), minutes.toInt()), days, name))
}

private fun dayOf(calendarDay: Int): DayOfWeek? = when (calendarDay) {
    Calendar.SUNDAY -> DayOfWeek.SUNDAY
    in Calendar.MONDAY..Calendar.SATURDAY -> DayOfWeek.of(calendarDay - 1)
    else -> null
}

internal fun readVideo(letter: Letter, knock: (HttpUrl) -> Knock): Read =
    sharedWatchUrl(letter.text(Intent.EXTRA_TEXT)?.take(LONGEST_LINK))?.let { Read.Understood(knock(it)) }
        ?: Read.NotUnderstood(Wrong.LINK)

internal fun String?.oneLine(longest: Int): String =
    orEmpty().take(MOST_LOOKED_AT).replace(NOT_WORDS, " ").trim().take(longest).trim()

private const val NAME = "name"
private const val LENGTH = "length"
const val MINUTES = "minutes"
internal const val LONGEST_NAME = 60
private const val LONGEST_SEARCH = 200
private const val LONGEST_LINK = 2_000
private const val MOST_LOOKED_AT = 1_000
private const val MINUTES_AN_HOUR = 60L
private const val SECONDS_A_MINUTE = 60L
private val TIMER_SECONDS = 1L..TimerLengths.LONGEST_MS / TimerLengths.SECOND_MS
private val SLEEP_MINUTES = 1L..240L
private val HOURS = 0L..23L
private val MINUTES_OF_AN_HOUR = 0L..59L
private val LENGTH_WORDS = Regex("""(?:(\d{1,2})h)?(?:(\d{1,4})m)?(?:(\d{1,5})s?)?""")
private val NOT_WORDS = Regex("""[\s\p{C}]+""")
