package com.dewijones92.totum.dailyalarms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** Only what a person does and what then sounds, so that each of these can be run against the rules as they were. */
class AnAlarmRingsWhenThePageSaysTest {

    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 10, 5)
    private val halfFive = LocalTime.of(17, 30)
    private var now = at(9, 0)
    private var asked = 0
    private var yesSays: LocalTime? = null
    private val putBack = mutableListOf<AlarmEffect.Notice>()
    private val rang = mutableListOf<LocalTime>()
    private val nagged = mutableListOf<LocalTime>()
    private val sounding = mutableSetOf<String>()

    private val ports = object : DailyAlarmPorts by NoDailyAlarmPorts {
        override fun showQuestion(alarm: DailyAlarm, question: AlarmEffect.ShowQuestion) {
            asked++
            yesSays = question.defaultTime
        }

        override fun putBack(alarm: DailyAlarm, shown: AlarmEffect.Notice) {
            putBack += shown
            yesSays = (shown as? AlarmEffect.ShowQuestion)?.defaultTime
        }

        override fun hideQuestion(alarmId: String) {
            yesSays = null
        }

        override fun ring(alarm: DailyAlarm, time: LocalTime) {
            rang += now.atZone(zone).toLocalTime()
            sounding += alarm.id
        }

        override fun stopRinging(alarmId: String) {
            sounding -= alarmId
        }

        override fun isSounding(alarmId: String) = alarmId in sounding

        override fun remind(alarm: DailyAlarm, time: LocalTime, nudge: Int) {
            nagged += now.atZone(zone).toLocalTime()
        }
    }

    private fun controller(vararg alarms: DailyAlarm) =
        DailyAlarmController(InMemoryDailyAlarmStore(alarms.toList()), ports, clock = { now }, zone = { zone })

    private fun at(hour: Int, minute: Int, date: LocalDate = monday): Instant =
        date.atTime(hour, minute).atZone(zone).toInstant()

    private fun DailyAlarmController.tickEachMinute(from: Instant, until: Instant) {
        now = from
        while (!now.isAfter(until)) {
            tickAll("alarm")
            now = now.plusSeconds(SECONDS_A_MINUTE)
        }
    }

    private fun DailyAlarmController.change(edit: DailyAlarm.() -> DailyAlarm) =
        update("page") { list -> list.map { it.edit() } }

    @Test
    fun `an alarm whose first ask is after its last ask asks, and rings once answered`() {
        val alarms = controller(
            DailyAlarm("pickup", enabled = true, askAt = LocalTime.of(17, 0), lastAskAt = LocalTime.of(16, 30)),
        )
        alarms.tickEachMinute(from = at(0, 0), until = at(17, 10))
        assertEquals(1, asked)

        assertTrue(alarms.answer("pickup", halfFive, "notification"))
        alarms.tickEachMinute(from = at(17, 11), until = at(17, 31))
        assertEquals(listOf(halfFive), rang)
    }

    @Test
    fun `an alarm made after its last ask rings today`() {
        val alarms = controller(DailyAlarm("other"))
        now = at(17, 0)
        alarms.addRepeating("Pick up", AlarmKind.ALARM, DailyAlarm.EVERY_DAY, halfFive, "sheet")

        alarms.tickEachMinute(from = at(17, 1), until = at(17, 31))

        assertEquals(listOf(halfFive), rang)
        assertEquals("it asks from tomorrow", 0, asked)
    }

    @Test
    fun `an alarm switched on after its last ask rings today`() {
        val alarms = controller(DailyAlarm("pickup"))
        now = at(17, 0)
        alarms.change { copy(enabled = true) }

        alarms.tickEachMinute(from = at(17, 1), until = at(17, 31))

        assertEquals(listOf(halfFive), rang)
    }

    @Test
    fun `an alarm the phone slept through the asks of does not ring`() {
        controller(DailyAlarm("pickup", enabled = true)).tickEachMinute(from = at(17, 0), until = at(18, 0))

        assertTrue(rang.isEmpty() && asked == 0)
    }

    @Test
    fun `a one-off moved while it is snoozed falls silent and rings at its new time`() {
        val alarms = controller(DailyAlarm("other"))
        alarms.addOneOff("Deploy", monday, LocalTime.of(19, 0), "sheet")
        val id = alarms.view.value.oneOffs.single().id
        now = at(19, 0)
        alarms.tickAll("alarm")
        alarms.dispatch(id, AlarmEvent.Snooze, "ring screen")

        assertTrue(alarms.retime(id, LocalTime.of(20, 0), "page"))
        assertTrue("the old ring sounds on", sounding.isEmpty())

        alarms.tickEachMinute(from = at(19, 1), until = at(20, 1))
        assertEquals(listOf(LocalTime.of(19, 0), LocalTime.of(20, 0)), rang)
    }

    @Test
    fun `a one-off moved while it rings falls silent and rings at its new time`() {
        val alarms = controller(DailyAlarm("other"))
        alarms.addOneOff("Deploy", monday, LocalTime.of(19, 0), "sheet")
        now = at(19, 0)
        alarms.tickAll("alarm")

        assertTrue(alarms.retime(alarms.view.value.oneOffs.single().id, LocalTime.of(20, 0), "page"))
        assertTrue("the old ring sounds on", sounding.isEmpty())

        alarms.tickEachMinute(from = at(19, 1), until = at(20, 1))
        assertEquals(listOf(LocalTime.of(19, 0), LocalTime.of(20, 0)), rang)
    }

    @Test
    fun `a one-off is never called moved when the clock went back past its new time`() {
        val sunday = LocalDate.of(2026, 10, 25)
        val alarms = controller(DailyAlarm("other"))
        val deploy = LocalTime.of(3, 0)
        alarms.addOneOff("Deploy", sunday, deploy, "sheet")
        val id = alarms.view.value.oneOffs.single().id
        now = Instant.parse("2026-10-25T01:10:00Z")

        val moved = alarms.retime(id, LocalTime.of(1, 30), "page")

        assertFalse(moved)
        assertEquals(deploy, alarms.view.value.oneOffs.single().defaultTime)
        assertEquals(DayState.Set(sunday, deploy), alarms.view.value.state(id))
    }

    @Test
    fun `a new time for today's weekday rings at the new time and not at the old`() {
        val alarms = controller(DailyAlarm("pickup", enabled = true))
        alarms.tickAll("alarm")
        alarms.answer("pickup", halfFive, "notification")
        alarms.change { copy(dayTimes = mapOf(DayOfWeek.MONDAY to LocalTime.of(16, 0))) }

        alarms.tickEachMinute(from = at(9, 1), until = at(16, 1))
        alarms.dispatch("pickup", AlarmEvent.Dismiss, "ring screen")
        alarms.tickEachMinute(from = at(16, 2), until = at(17, 31))

        assertEquals(listOf(LocalTime.of(16, 0)), rang)
    }

    @Test
    fun `a new time while the question is up is what its Yes sets, and nothing asks again for it`() {
        val quarterTo = LocalTime.of(16, 45)
        val alarms = controller(DailyAlarm("pickup", enabled = true))
        alarms.tickEachMinute(from = at(8, 0), until = at(8, 10))
        alarms.change { copy(dayTimes = mapOf(DayOfWeek.MONDAY to quarterTo)) }
        assertEquals("one ask, and no second sound", 1, asked)

        assertTrue(alarms.answer("pickup", checkNotNull(yesSays), "notification"))
        alarms.tickEachMinute(from = at(8, 11), until = at(16, 46))

        assertEquals(listOf(quarterTo), rang)
    }

    @Test
    fun `a new time for today that has gone does not ring, now or at the old time`() {
        val alarms = controller(DailyAlarm("pickup", enabled = true))
        alarms.tickAll("alarm")
        alarms.answer("pickup", halfFive, "notification")
        now = at(17, 0)
        alarms.change { copy(dayTimes = mapOf(DayOfWeek.MONDAY to LocalTime.of(16, 45))) }

        alarms.tickEachMinute(from = at(17, 0), until = at(18, 0))

        assertTrue("$rang", rang.isEmpty())
    }

    @Test
    fun `a reminder whose day is switched off today does not nag, and does once it is switched on again`() {
        val alarms = controller(DailyAlarm.FRIDGE)
        alarms.tickAll("startup")
        alarms.change { copy(days = days - DayOfWeek.MONDAY) }
        alarms.tickEachMinute(from = at(9, 1), until = at(21, 1))
        assertTrue("$nagged", nagged.isEmpty())

        now = at(20, 0)
        alarms.change { copy(days = days + DayOfWeek.MONDAY) }
        alarms.tickEachMinute(from = at(20, 1), until = at(21, 1))
        assertEquals(listOf(LocalTime.of(21, 0)), nagged)
    }

    @Test
    fun `an alarm that was answered for today rings although its day is switched off`() {
        val alarms = controller(DailyAlarm("pickup", enabled = true))
        alarms.tickAll("alarm")
        alarms.answer("pickup", halfFive, "notification")
        alarms.change { copy(days = days - DayOfWeek.MONDAY) }

        alarms.tickEachMinute(from = at(9, 1), until = at(17, 31))

        assertEquals(listOf(halfFive), rang)
    }

    @Test
    fun `an undone delete after the last ask brings back today as it was set`() {
        val alarms = controller(DailyAlarm("other"))
        now = at(17, 0)
        val made = alarms.addRepeating("Pick up", AlarmKind.ALARM, DailyAlarm.EVERY_DAY, halfFive, "sheet")
        alarms.restore(checkNotNull(alarms.remove(made.id, "page")), "undo")

        alarms.tickEachMinute(from = at(17, 1), until = at(17, 31))

        assertEquals(listOf(halfFive), rang)
    }

    @Test
    fun `an undone delete brings back the question that was up, without a sound, and its Yes rings`() {
        val alarms = controller(DailyAlarm("pickup", enabled = true))
        alarms.tickEachMinute(from = at(8, 0), until = at(16, 40))
        val asks = asked
        now = at(16, 41)
        val deleted = checkNotNull(alarms.remove("pickup", "page"))
        assertEquals("the question is gone with it", null, yesSays)
        alarms.restore(deleted, "undo")
        assertEquals(asks, asked)

        assertTrue(alarms.answer("pickup", checkNotNull(yesSays), "notification"))
        alarms.tickEachMinute(from = at(16, 42), until = at(17, 31))

        assertEquals(listOf(halfFive), rang)
    }

    @Test
    fun `an undone delete brings back a reminder that had nagged for the last time, without a sound`() {
        val alarms = controller(DailyAlarm.FRIDGE)
        alarms.tickEachMinute(from = at(9, 0), until = at(23, 0))
        val nags = nagged.toList()
        alarms.restore(checkNotNull(alarms.remove("fridge", "page")), "undo")

        val shown = putBack.single() as AlarmEffect.Remind
        assertEquals(DailyAlarm.REMINDER_NUDGES, shown.nudge)
        assertEquals(nags, nagged)
    }

    @Test
    fun `an alarm whose time had gone does not ring at a new time on a day switched off`() {
        val alarms = controller(DailyAlarm("other"))
        now = at(20, 0)
        val made = alarms.addRepeating("Up", AlarmKind.ALARM, DailyAlarm.EVERY_DAY, LocalTime.of(7, 0), "sheet")
        alarms.change { copy(days = days - DayOfWeek.MONDAY) }
        alarms.retime(made.id, LocalTime.of(21, 0), "page")

        alarms.tickEachMinute(from = at(20, 1), until = at(21, 31))

        assertTrue("$rang", rang.isEmpty())
    }

    private companion object {
        const val SECONDS_A_MINUTE = 60L
    }
}
