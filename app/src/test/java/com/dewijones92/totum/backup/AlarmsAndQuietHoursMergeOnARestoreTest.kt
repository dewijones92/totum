package com.dewijones92.totum.backup

import com.dewijones92.totum.dailyalarms.DailyAlarm
import com.dewijones92.totum.dailyalarms.DailyAlarmController
import com.dewijones92.totum.dailyalarms.QuietGroup
import com.dewijones92.totum.dailyalarms.WorkAppsSettings
import com.dewijones92.totum.dailyalarms.mergedAlarms
import com.dewijones92.totum.dailyalarms.withoutTheDeleted
import com.dewijones92.totum.workapps.mergedWorkApps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime

/** A restore on a new phone brings the alarms and quiet hours back; on a phone in use it changes none of them. */
class AlarmsAndQuietHoursMergeOnARestoreTest {

    private val today = LocalDate.of(2026, 12, 24)
    private val factoryPickup = DailyAlarm(id = DailyAlarmController.PICKUP_ID)
    private val savedPickup = factoryPickup.copy(enabled = true, defaultTime = LocalTime.of(16, 45))
    private val savedFridge = DailyAlarm.FRIDGE.copy(enabled = false)

    private fun oneOff(id: String, date: LocalDate) = DailyAlarm.oneOff(id, "Dentist", date, LocalTime.of(9, 0))

    @Test
    fun `a new phone's untouched alarms give way to the backup's`() {
        val merged = mergedAlarms(listOf(factoryPickup, DailyAlarm.FRIDGE), listOf(savedPickup, savedFridge), today)

        assertEquals(listOf(savedPickup, savedFridge), merged)
    }

    @Test
    fun `an alarm changed on this phone stays as it is`() {
        val mine = factoryPickup.copy(enabled = true, defaultTime = LocalTime.of(18, 0))

        assertEquals(listOf(mine), mergedAlarms(listOf(mine), listOf(savedPickup), today))
    }

    @Test
    fun `alarms this phone lacks are added after its own, except a one-off whose day has gone`() {
        val yesterday = oneOff("once-1", today.minusDays(1))
        val todays = oneOff("once-2", today)
        val tomorrow = oneOff("once-3", today.plusDays(1))

        val merged = mergedAlarms(listOf(savedPickup), listOf(tomorrow, yesterday, todays), today)

        assertEquals(listOf(savedPickup, tomorrow, todays), merged)
    }

    @Test
    fun `a backup without this phone's alarms takes none away, changed or not`() {
        val phone = listOf(savedPickup, DailyAlarm.FRIDGE)
        val bins = oneOff("once-4", today)

        assertEquals(phone, mergedAlarms(phone, emptyList(), today))
        assertEquals(phone + bins, mergedAlarms(phone, listOf(bins), today))
        assertEquals(listOf(factoryPickup), mergedAlarms(listOf(factoryPickup), emptyList(), today))
    }

    @Test
    fun `on a new phone the deleted ones go, a reminder that is on only for an empty list, a changed one never`() {
        val bins = oneOff("once-4", today)

        assertEquals(emptyList<DailyAlarm>(), withoutTheDeleted(listOf(factoryPickup, DailyAlarm.FRIDGE), emptyList()))
        assertEquals(
            listOf(DailyAlarm.FRIDGE, bins),
            withoutTheDeleted(listOf(factoryPickup, DailyAlarm.FRIDGE, bins), listOf(bins)),
        )
        assertEquals(listOf(savedPickup), withoutTheDeleted(listOf(savedPickup), emptyList()))
    }

    private val until = Instant.parse("2026-12-24T15:00:00Z")
    private val work = QuietGroup.work()
    private val savedWork = work.copy(name = "The office", pausedUntil = until)
    private val club = work.copy(id = "club", name = "The club", packages = listOf("org.example.club"))

    @Test
    fun `a new phone's untouched quiet group gives way to the backup's, but not to a pause that was on then`() {
        val merged = mergedWorkApps(
            WorkAppsSettings(),
            WorkAppsSettings(enabled = true, groups = listOf(savedWork, club.copy(pausedUntil = until))),
        )

        assertTrue(merged.enabled)
        assertEquals(listOf(savedWork.copy(pausedUntil = null), club), merged.groups)
    }

    @Test
    fun `a quiet group changed on this phone keeps its own name and its own pause`() {
        val mine = work.copy(name = "My work", pausedUntil = until)

        val merged = mergedWorkApps(
            WorkAppsSettings(enabled = true, groups = listOf(mine)),
            WorkAppsSettings(enabled = false, groups = listOf(savedWork)),
        )

        assertTrue("a backup with quiet hours off switched them off here", merged.enabled)
        assertEquals(listOf(mine), merged.groups)
    }

    @Test
    fun `quiet hours off on both stay off`() {
        assertFalse(mergedWorkApps(WorkAppsSettings(), WorkAppsSettings()).enabled)
    }
}
