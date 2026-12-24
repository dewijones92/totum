package com.dewijones92.totum.dailyalarms

import com.dewijones92.totum.dailyalarms.DayState.Asking
import com.dewijones92.totum.dailyalarms.DayState.Done
import com.dewijones92.totum.dailyalarms.DayState.Idle
import com.dewijones92.totum.dailyalarms.DayState.Reminding
import com.dewijones92.totum.dailyalarms.DayState.Ringing
import com.dewijones92.totum.dailyalarms.DayState.Set
import com.dewijones92.totum.dailyalarms.DayState.Snoozed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class RingRecoveryTest {

    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 10, 5)
    private val tuesday = monday.plusDays(1)
    private val halfFive = LocalTime.of(17, 30)
    private val lateEvening = LocalTime.of(23, 50)
    private val alarm = DailyAlarm(id = "pickup", enabled = true)
    private val deploy = DailyAlarm.oneOff("once-1", "Deployed to production", monday, halfFive)

    private fun at(hour: Int, minute: Int = 0, date: LocalDate = monday): Instant =
        ZonedDateTime.of(date.atTime(hour, minute), zone).toInstant()

    private fun tick(state: DayState, now: Instant, which: DailyAlarm = alarm, sounding: Boolean = false) =
        DailyAlarmMachine.apply(which, state, AlarmEvent.Tick, now, zone, sounding)

    private val AlarmResult.rings: Int get() = effects.count { it is AlarmEffect.Ring }

    @Test
    fun `an alarm that was ringing when the phone died rings again within the half hour`() {
        val back = tick(Ringing(monday, halfFive), at(17, 50))

        assertEquals(Ringing(monday, halfFive), back.state)
        assertEquals(1, back.rings)
        assertTrue(back.notes.toString(), back.notes.any { it.startsWith("recovered") })
    }

    @Test
    fun `later than that it is missed, not rung hours late`() {
        val back = tick(Ringing(monday, halfFive), at(18, 0))

        assertEquals(Done(monday, Outcome.MISSED), back.state)
        assertEquals(0, back.rings)
        assertEquals(at(8, 0, tuesday), back.nextWake)
        assertTrue(back.notes.toString(), back.notes.any { it.startsWith("missed") })
    }

    @Test
    fun `an alarm already sounding is never rung a second time`() {
        val still = tick(Ringing(monday, halfFive), at(17, 31), sounding = true)

        assertEquals(Ringing(monday, halfFive), still.state)
        assertEquals(emptyList<AlarmEffect>(), still.effects)
        assertEquals(at(17, 32), still.nextWake)
    }

    @Test
    fun `an alarm left sounding past the half hour goes on, and the next day still has a wake`() {
        val still = tick(Ringing(monday, halfFive), at(19), sounding = true)

        assertEquals(Ringing(monday, halfFive), still.state)
        assertEquals(at(8, 0, tuesday), still.nextWake)
    }

    @Test
    fun `a phone stuck on last week's ring asks again at its first tick`() {
        val today = monday.plusDays(7)
        val back = tick(Ringing(monday, halfFive), at(12, 0, today))

        assertEquals(Asking(today, asks = 1), back.state)
        assertEquals(0, back.rings)
        assertNotNull(back.nextWake)
    }

    @Test
    fun `rung just before midnight and cut off, it rings again just after`() {
        val back = tick(Ringing(monday, lateEvening), at(0, 5, tuesday))

        assertEquals(Ringing(monday, lateEvening), back.state)
        assertEquals(1, back.rings)
    }

    @Test
    fun `set just before midnight and the phone was off, it still rings just after`() {
        val back = tick(Set(monday, lateEvening), at(0, 5, tuesday))

        assertEquals(Ringing(monday, lateEvening), back.state)
        assertEquals(1, back.rings)
    }

    @Test
    fun `a phone switched off while snoozed rings again in time, and not hours late`() {
        val snoozed = Snoozed(monday, halfFive, at(17, 36))

        assertEquals(Ringing(monday, halfFive, snoozedUntil = at(17, 36)), tick(snoozed, at(18, 5)).state)
        val late = tick(snoozed, at(21))
        assertEquals(Done(monday, Outcome.MISSED), late.state)
        assertEquals(0, late.rings)
        assertEquals(Asking(tuesday, asks = 1), tick(snoozed, at(9, 0, tuesday)).state)
    }

    @Test
    fun `a ring after many snoozes counts its half hour from the last snooze`() {
        val ringing = Ringing(monday, halfFive, snoozedUntil = at(18, 30))

        assertEquals(1, tick(ringing, at(18, 45)).rings)
        assertEquals(Done(monday, Outcome.MISSED), tick(ringing, at(19, 0)).state)
    }

    @Test
    fun `a clock that starts up wrong waits for the time instead of ringing at once`() {
        assertEquals(Set(monday, halfFive), tick(Ringing(monday, halfFive), at(3)).state)
        assertEquals(
            Snoozed(monday, halfFive, at(17, 36)),
            tick(Ringing(monday, halfFive, snoozedUntil = at(17, 36)), at(3)).state,
        )
    }

    @Test
    fun `a one-off cut off while ringing rings again, or is kept as missed`() {
        assertEquals(1, tick(Ringing(monday, halfFive), at(17, 40), deploy).rings)
        assertEquals(Done(tuesday, Outcome.MISSED), tick(Ringing(monday, halfFive), at(9, 0, tuesday), deploy).state)
    }

    @Test
    fun `whatever state a repeating alarm is in, a tick leaves it with a next wake`() {
        val states = listOf(
            Idle,
            Asking(monday, asks = 1),
            Set(monday, halfFive),
            Ringing(monday, halfFive),
            Snoozed(monday, halfFive, at(17, 36)),
            Reminding(monday, halfFive, nudges = 1, next = at(17, 40)),
            Reminding(monday, halfFive, nudges = 3, next = null),
            Done(monday, Outcome.RANG),
        )
        val kinds = AlarmKind.entries.map { alarm.copy(kind = it) }
        val times = listOf(at(7), at(17, 30), at(17, 45), at(18, 30), at(0, 5, tuesday), at(12, 0, tuesday))
        val moments = times.flatMap { now -> listOf(now to false, now to true) }
        for (which in kinds) {
            for (state in states) {
                for ((now, sounding) in moments) {
                    val wake = tick(state, now, which, sounding).nextWake
                    assertNotNull("${which.kind}: $state at $now, sounding=$sounding", wake)
                }
            }
        }
    }
}
