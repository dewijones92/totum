package com.dewijones92.totum.dailyalarms

import com.dewijones92.totum.dailyalarms.DayState.Asking
import com.dewijones92.totum.dailyalarms.DayState.Done
import com.dewijones92.totum.dailyalarms.DayState.Idle
import com.dewijones92.totum.dailyalarms.DayState.Set
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class AsksAtLeastOnceTest {

    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 10, 5)
    private val halfFive = LocalTime.of(17, 30)
    private val crossed = DailyAlarm(
        id = "pickup",
        enabled = true,
        askAt = LocalTime.of(17, 0),
        lastAskAt = LocalTime.of(16, 30),
    )

    private fun at(hour: Int, minute: Int = 0): Instant = monday.atTime(hour, minute).atZone(zone).toInstant()
    private fun tick(alarm: DailyAlarm, state: DayState, now: Instant) =
        DailyAlarmMachine.apply(alarm, state, AlarmEvent.Tick, now, zone)

    @Test
    fun `a first ask after the last ask asks once, and the question stays until the alarm's time`() {
        val asked = tick(crossed, Idle, at(17))

        assertEquals(Asking(monday, asks = 1), asked.state)
        assertTrue("it says it is the only one", (asked.effects.single() as AlarmEffect.ShowQuestion).last)
        assertEquals(at(17, 30), asked.nextWake)
        val later = tick(crossed, asked.state, at(17, 10))
        assertEquals(asked.state, later.state)
        assertTrue("it does not ask twice", later.effects.isEmpty())
        assertEquals(Done(monday, Outcome.UNANSWERED), tick(crossed, asked.state, at(17, 30)).state)
    }

    @Test
    fun `answering the only ask sets the alarm, and it rings`() {
        val set = DailyAlarmMachine.apply(
            crossed,
            tick(crossed, Idle, at(17)).state,
            AlarmEvent.Answer(halfFive),
            at(17, 5),
            zone,
        )

        assertEquals(Set(monday, halfFive), set.state)
        assertTrue(tick(crossed, set.state, at(17, 30)).effects.any { it is AlarmEffect.Ring })
    }

    @Test
    fun `putting the two in order again goes on asking the same day`() {
        val crossedForNow = crossed.copy(askAt = LocalTime.of(8, 0), lastAskAt = LocalTime.of(7, 0))
        val asked = tick(crossedForNow, Idle, at(8)).state
        val quiet = tick(crossedForNow, asked, at(9, 30))
        assertTrue(quiet.effects.isEmpty())

        val inOrder = crossedForNow.copy(lastAskAt = LocalTime.of(16, 30))
        assertEquals(Asking(monday, asks = 2), tick(inOrder, quiet.state, at(10)).state)
    }

    @Test
    fun `whatever the two ask times are, a day asks before the alarm's time or rings without asking`() {
        for (first in 0..23) {
            for (last in 0..23) {
                val alarm = crossed.copy(askAt = LocalTime.of(first, 0), lastAskAt = LocalTime.of(last, 0))
                val day = followADay(alarm)
                val name = "first ask $first, last ask $last: $day"
                if (alarm.asksOn(monday.dayOfWeek)) {
                    assertTrue(name, day.asked.isNotEmpty() && day.asked.all { it.isBefore(at(17, 30)) })
                } else {
                    assertTrue(name, day.rang)
                }
            }
        }
    }

    private data class Day(val asked: List<Instant>, val rang: Boolean)

    private fun followADay(alarm: DailyAlarm): Day {
        val asked = mutableListOf<Instant>()
        var state: DayState = Idle
        var now = at(0)
        repeat(MOST_WAKES) {
            val result = tick(alarm, state, now)
            if (result.effects.any { it is AlarmEffect.ShowQuestion }) asked += now
            if (result.effects.any { it is AlarmEffect.Ring }) return Day(asked, rang = true)
            state = result.state
            val next = result.nextWake
            if (next == null || next.atZone(zone).toLocalDate() != monday) return Day(asked, rang = false)
            now = next
        }
        error("$alarm never got through its day")
    }

    private companion object {
        const val MOST_WAKES = 40
    }
}
