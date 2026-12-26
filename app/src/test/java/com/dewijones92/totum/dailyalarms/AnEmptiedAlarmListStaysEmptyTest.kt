package com.dewijones92.totum.dailyalarms

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset

class AnEmptiedAlarmListStaysEmptyTest {

    private val now = Instant.parse("2026-12-26T09:00:00Z")
    private val today = LocalDate.of(2026, 12, 26)
    private val pickup = DailyAlarm(id = DailyAlarmController.PICKUP_ID)

    private fun started(store: DailyAlarmStore) = DailyAlarmController(
        store,
        NoDailyAlarmPorts,
        clock = { now },
        zone = { ZoneOffset.UTC },
        seeds = listOf(DailyAlarm.FRIDGE),
    )

    private fun idsOn(store: DailyAlarmStore) = started(store).view.value.alarms.map { it.id }

    private fun DailyAlarmController.deleteAll() = view.value.alarms.forEach { remove(it.id, "page") }

    @Test
    fun `a new phone gets Pick up time, switched off, and the fridge reminder`() {
        val alarms = started(InMemoryDailyAlarmStore(alarms = emptyList())).view.value.alarms

        assertEquals(listOf(pickup, DailyAlarm.FRIDGE), alarms)
    }

    @Test
    fun `every alarm deleted, none comes back after a restart`() {
        val store = InMemoryDailyAlarmStore(alarms = emptyList())
        started(store).deleteAll()

        assertEquals(emptyList<String>(), idsOn(store))
        assertEquals("nor after the next one", emptyList<String>(), idsOn(store))
    }

    @Test
    fun `an older version's phone with alarms counts as set up`() {
        val store = InMemoryDailyAlarmStore(alarms = listOf(pickup), seeded = setOf("fridge"))
        started(store).deleteAll()

        assertEquals(emptyList<String>(), idsOn(store))
    }

    @Test
    fun `an older version's phone on which every alarm was deleted stays empty`() {
        val store = InMemoryDailyAlarmStore(alarms = emptyList(), seeded = setOf("fridge"))

        assertEquals(emptyList<String>(), idsOn(store))
    }

    @Test
    fun `an older version's backup restored on a new phone counts as set up`() {
        val gym = DailyAlarm.oneOff("once-1", "Gym bag", today.plusDays(1), LocalTime.of(9, 0))
        val store = InMemoryDailyAlarmStore(alarms = emptyList())
        val phone = started(store)
        phone.update("backup restore") { mergedAlarms(it, listOf(pickup.copy(enabled = true), gym), today) }
        assertEquals(listOf("pickup", "fridge", "once-1"), phone.view.value.alarms.map { it.id })

        phone.deleteAll()

        assertEquals(emptyList<String>(), idsOn(store))
    }

    @Test
    fun `a backup with an empty list, restored on a new phone, is still empty after a restart`() {
        val store = InMemoryDailyAlarmStore(alarms = emptyList())
        started(store).update("backup restore") { mergedAlarms(it, emptyList(), today) }

        assertEquals(emptyList<String>(), idsOn(store))
    }
}
