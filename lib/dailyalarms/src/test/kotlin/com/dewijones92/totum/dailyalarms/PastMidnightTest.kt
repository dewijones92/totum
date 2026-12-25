package com.dewijones92.totum.dailyalarms

import com.dewijones92.totum.dailyalarms.DayState.Done
import com.dewijones92.totum.dailyalarms.DayState.Ringing
import com.dewijones92.totum.dailyalarms.DayState.Set
import com.dewijones92.totum.dailyalarms.DayState.Snoozed
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class PastMidnightTest {

    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 10, 5)
    private val tuesday = monday.plusDays(1)
    private val lateEvening = LocalTime.of(23, 50)
    private val halfSix = LocalTime.of(6, 30)
    private val evening = DailyAlarm(id = "late", enabled = true, defaultTime = lateEvening)
    private val early = DailyAlarm.repeating("wake", "Wake up", AlarmKind.ALARM, DailyAlarm.WEEKDAYS, halfSix)

    private fun at(hour: Int, minute: Int = 0, date: LocalDate = monday): Instant =
        ZonedDateTime.of(date.atTime(hour, minute), zone).toInstant()

    private fun run(alarm: DailyAlarm, state: DayState, event: AlarmEvent, now: Instant, sounding: Boolean = false) =
        DailyAlarmMachine.apply(alarm, state, event, now, zone, sounding)

    @Test
    fun `dismissing after midnight ends the day that rang, and the new day still asks`() {
        val done = run(evening, Ringing(monday, lateEvening), AlarmEvent.Dismiss, at(0, 5, tuesday), sounding = true)

        assertEquals(Done(monday, Outcome.RANG), done.state)
        assertEquals(at(8, 0, tuesday), done.nextWake)
        val morning = run(evening, done.state, AlarmEvent.Tick, at(8, 0, tuesday))
        assertEquals(DayState.Asking(tuesday, asks = 1), morning.state)
    }

    @Test
    fun `dismissing a snooze after midnight ends the day that rang too`() {
        val snoozed = Snoozed(monday, lateEvening, at(0, 5, tuesday))

        assertEquals(Done(monday, Outcome.RANG), run(evening, snoozed, AlarmEvent.Dismiss, at(0, 2, tuesday)).state)
    }

    @Test
    fun `an alarm left ringing overnight does not cost the next day its early alarm`() {
        val done = run(early, Ringing(monday, halfSix), AlarmEvent.Dismiss, at(0, 5, tuesday), sounding = true)

        assertEquals("the new day has begun, so it is set at once", at(0, 5, tuesday), done.nextWake)
        val set = run(early, done.state, AlarmEvent.Tick, at(0, 5, tuesday))
        assertEquals(Set(tuesday, halfSix, byItself = true), set.state)
        assertEquals(at(6, 30, tuesday), set.nextWake)
    }

    @Test
    fun `a snooze over midnight still shows as snoozed`() {
        val until = at(0, 5, tuesday)
        val board = alarmBoard(
            listOf(evening),
            mapOf("late" to Snoozed(monday, lateEvening, until)),
            at(0, 2, tuesday),
            zone,
        )

        assertEquals(RowStatus.Snoozed(until), board.rows.single().status)
    }
}
