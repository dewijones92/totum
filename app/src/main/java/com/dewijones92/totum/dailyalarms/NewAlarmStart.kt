package com.dewijones92.totum.dailyalarms

import android.content.Intent
import java.time.DayOfWeek
import java.time.LocalTime

data class NewAlarmStart(val title: String = "", val time: LocalTime? = null, val days: Set<DayOfWeek> = emptySet()) {

    internal val customDays: String get() = days.sorted().joinToString(",")

    internal val repeat: Repeat
        get() = when (days) {
            emptySet<DayOfWeek>() -> Repeat.ONCE
            DailyAlarm.EVERY_DAY -> Repeat.EVERY_DAY
            DailyAlarm.WEEKDAYS -> Repeat.WEEKDAYS
            else -> Repeat.CUSTOM
        }

    fun into(intent: Intent): Intent = intent
        .putExtra(TITLE, title)
        .putExtra(TIME, time?.toString())
        .putExtra(DAYS, customDays)

    companion object {
        private const val TITLE = "new.title"
        private const val TIME = "new.time"
        private const val DAYS = "new.days"

        fun from(intent: Intent): NewAlarmStart = NewAlarmStart(
            title = intent.getStringExtra(TITLE).orEmpty(),
            time = intent.getStringExtra(TIME)?.let(LocalTime::parse),
            days = Repeat.parse(intent.getStringExtra(DAYS).orEmpty()),
        )
    }
}
