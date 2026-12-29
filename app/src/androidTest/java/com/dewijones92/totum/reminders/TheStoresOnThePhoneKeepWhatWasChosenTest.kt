package com.dewijones92.totum.reminders

import com.dewijones92.totum.bedtime.SharedPrefsBedtimeStore
import com.dewijones92.totum.dailyalarms.DailyAlarm
import com.dewijones92.totum.dailyalarms.DailyAlarmController
import com.dewijones92.totum.dailyalarms.NoDailyAlarmPorts
import com.dewijones92.totum.dailyalarms.SharedPrefsDailyAlarmStore
import com.dewijones92.totum.support.StoresOfTheirOwn
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.Instant

class TheStoresOnThePhoneKeepWhatWasChosenTest {

    private val stores = StoresOfTheirOwn()

    @After
    fun tidy() = stores.delete()

    @Test
    fun aDeclinedNightAndTheHoursAreReadBackAsTheyWereWritten() {
        val night = BedtimeNight(Instant.parse("2026-11-06T22:00:00Z"), Instant.parse("2026-11-07T06:00:00Z"))
        val settings = BedtimeSettings(enabled = true, wakeMinuteOfDay = 8 * 60)

        SharedPrefsBedtimeStore(stores).run {
            save(settings)
            saveDeclined(night)
        }

        assertEquals(night, SharedPrefsBedtimeStore(stores).loadDeclined())
        assertEquals(settings, SharedPrefsBedtimeStore(stores).load())

        SharedPrefsBedtimeStore(stores).saveDeclined(null)
        assertEquals(null, SharedPrefsBedtimeStore(stores).loadDeclined())
    }

    @Test
    fun everyAlarmDeletedNoneComesBack() {
        val first = alarmsFromTheStore()
        assertEquals(listOf("pickup", "fridge"), first.view.value.alarms.map { it.id })

        first.view.value.alarms.forEach { first.remove(it.id, "test") }

        assertEquals(emptyList<DailyAlarm>(), alarmsFromTheStore().view.value.alarms)
    }

    @Test
    fun aStoreThatAsksForTheApplicationStaysOutOfTheRealOnesToo() = assertSame(stores, stores.applicationContext)

    private fun alarmsFromTheStore() = DailyAlarmController(
        SharedPrefsDailyAlarmStore(stores),
        NoDailyAlarmPorts,
        seeds = listOf(DailyAlarm.FRIDGE),
    )
}
