package com.dewijones92.totum.dailyalarms

import java.time.LocalTime

data class SoundingAlarm(val alarmId: String, val time: LocalTime)

class Ringers {
    private val sounding = LinkedHashMap<String, LocalTime>()

    val ids: Set<String>
        @Synchronized get() = sounding.keys.toSet()

    @Synchronized
    fun add(alarmId: String, time: LocalTime) {
        sounding.remove(alarmId)
        sounding[alarmId] = time
    }

    @Synchronized
    fun remove(alarmId: String) {
        sounding.remove(alarmId)
    }

    @Synchronized
    fun clear() = sounding.clear()

    @Synchronized
    fun latest(): SoundingAlarm? = sounding.entries.lastOrNull()?.let { SoundingAlarm(it.key, it.value) }
}
