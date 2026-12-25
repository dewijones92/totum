package com.dewijones92.totum.dailyalarms

import com.dewijones92.totum.dailyalarms.DayState.Asking
import com.dewijones92.totum.dailyalarms.DayState.Done
import com.dewijones92.totum.dailyalarms.DayState.Idle
import com.dewijones92.totum.dailyalarms.DayState.Reminding
import com.dewijones92.totum.dailyalarms.DayState.Ringing
import com.dewijones92.totum.dailyalarms.DayState.Set
import com.dewijones92.totum.dailyalarms.DayState.Snoozed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class AnEditReachesTodayTest {

    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 10, 5)
    private val tuesday = monday.plusDays(1)
    private val halfFive = LocalTime.of(17, 30)
    private val six = LocalTime.of(18, 0)
    private val pickup = DailyAlarm(id = "pickup", enabled = true)
    private val fridge = DailyAlarm.FRIDGE
    private val nine = LocalTime.of(21, 0)

    private fun at(hour: Int, minute: Int = 0, date: LocalDate = monday): Instant =
        date.atTime(hour, minute).atZone(zone).toInstant()

    private fun edit(
        before: DailyAlarm?,
        after: DailyAlarm,
        state: DayState,
        now: Instant,
        movedBy: Duration? = null,
        sounding: Boolean = false,
    ) = DailyAlarmMachine.apply(after, state, AlarmEvent.Edited(before, movedBy), now, zone, sounding)

    private fun tick(alarm: DailyAlarm, state: DayState, now: Instant) =
        DailyAlarmMachine.apply(alarm, state, AlarmEvent.Tick, now, zone)

    private fun nothing(time: LocalTime, byItself: Boolean = true) =
        Done(monday, Outcome.CANCELLED, gone = Set(monday, time, byItself))

    private val waysToSwitchItOn = mapOf(
        "made" to null,
        "switched on" to pickup.copy(enabled = false),
        "today's day switched on" to pickup.copy(days = pickup.days - DayOfWeek.MONDAY),
    )

    @Test
    fun `switched on, it waits for its ask, asks, or is set without asking, and never for a time that has gone`() {
        val found = mapOf(
            at(7) to Idle,
            at(8) to Asking(monday, asks = 1),
            at(16, 29) to Asking(monday, asks = 1),
            at(16, 30) to Set(monday, halfFive, byItself = true),
            at(17, 29) to Set(monday, halfFive, byItself = true),
            at(17, 30) to nothing(halfFive),
            at(17, 40) to nothing(halfFive),
            at(23, 59) to nothing(halfFive),
        )
        waysToSwitchItOn.forEach { (way, before) ->
            found.forEach { (now, expected) ->
                assertEquals("$way at $now", expected, edit(before, pickup, Idle, now).state)
            }
        }
    }

    @Test
    fun `set after the last ask it rings at its time`() {
        waysToSwitchItOn.forEach { (way, before) ->
            val set = edit(before, pickup, Idle, at(17))
            assertEquals(way, at(17, 30), set.nextWake)
            assertTrue(way, tick(pickup, set.state, at(17, 30)).effects.any { it is AlarmEffect.Ring })
        }
    }

    @Test
    fun `a phone that was off past the last ask still has no alarm`() {
        assertEquals(Done(monday, Outcome.UNANSWERED), tick(pickup, Idle, at(17)).state)
        val renamed = edit(pickup.copy(label = "Old name"), pickup, Idle, at(17))
        assertEquals("another edit is no switching on", Done(monday, Outcome.UNANSWERED), renamed.state)
    }

    @Test
    fun `switched on on a day that is not one of its days it waits for the next`() {
        val saturday = monday.plusDays(5)
        val made = edit(null, pickup, Idle, at(17, 0, saturday))

        assertEquals(Idle, made.state)
        assertEquals(at(8, 0, monday.plusDays(7)), made.nextWake)
    }

    @Test
    fun `switching the day on leaves a day that is settled alone`() {
        val before = pickup.copy(days = pickup.days - DayOfWeek.MONDAY)
        val settled = listOf(
            Set(monday, six),
            Done(monday, Outcome.RANG),
            Done(monday, Outcome.DECLINED),
            Done(monday, Outcome.CANCELLED),
        )
        settled.forEach { assertEquals(it, edit(before, pickup, it, at(17)).state) }
    }

    @Test
    fun `an alarm made in the evening for the morning is not called missed, and is set from midnight`() {
        val early = DailyAlarm.repeating("wake", "Up", AlarmKind.ALARM, DailyAlarm.EVERY_DAY, LocalTime.of(7, 0))
        val made = edit(null, early, Idle, at(20))

        assertEquals(nothing(LocalTime.of(7, 0)), made.state)
        assertEquals(at(0, 0, tuesday), made.nextWake)
        val midnight = tick(early, made.state, at(0, 0, tuesday))
        assertEquals(Set(tuesday, LocalTime.of(7, 0), byItself = true), midnight.state)
    }

    @Test
    fun `today's day switched off ends what nobody chose for today and keeps what somebody did`() {
        val snoozed = Snoozed(monday, halfFive, at(17, 36))
        val expected = mapOf(
            Idle to Idle,
            Asking(monday, asks = 3) to Idle,
            Set(monday, halfFive, byItself = true) to Idle,
            Set(monday, halfFive) to Set(monday, halfFive),
            Set(monday, six) to Set(monday, six),
            snoozed to snoozed,
            Done(monday, Outcome.RANG) to Done(monday, Outcome.RANG),
            Done(monday, Outcome.CANCELLED) to Done(monday, Outcome.CANCELLED),
        )
        expected.forEach { (state, then) ->
            val off = edit(pickup, pickup.copy(days = pickup.days - DayOfWeek.MONDAY), state, at(17, 10))
            assertEquals("$state", then, off.state)
        }
    }

    @Test
    fun `what sounds goes on sounding when its day is switched off`() {
        val ringing = Ringing(monday, halfFive)
        val off = edit(
            pickup,
            pickup.copy(days = pickup.days - DayOfWeek.MONDAY),
            ringing,
            at(17, 31),
            sounding = true,
        )
        assertEquals(ringing, off.state)
        val nagging = Reminding(monday, nine, nudges = 2, next = at(21, 20))
        val quiet = edit(fridge, fridge.copy(days = fridge.days - DayOfWeek.MONDAY), nagging, at(21, 12))
        assertEquals(nagging, quiet.state)
    }

    @Test
    fun `today's day switched off and on again brings today back`() {
        val pickupOff = pickup.copy(days = pickup.days - DayOfWeek.MONDAY)
        val fridgeOff = fridge.copy(days = fridge.days - DayOfWeek.MONDAY)
        listOf(
            Triple(pickup to pickupOff, at(7), Idle),
            Triple(pickup to pickupOff, at(17), Set(monday, halfFive, byItself = true)),
            Triple(pickup to pickupOff, at(17), Set(monday, six)),
            Triple(fridge to fridgeOff, at(10), Set(monday, nine, byItself = true)),
        ).forEach { (alarm, now, state) ->
            val (on, off) = alarm
            assertEquals("$state", state, edit(off, on, edit(on, off, state, now).state, now).state)
        }
    }

    @Test
    fun `a time that had gone does not come back on a day switched off, unless it was chosen for today`() {
        val seven = LocalTime.of(7, 0)
        val wake = DailyAlarm.repeating("wake", "Up", AlarmKind.ALARM, DailyAlarm.EVERY_DAY, seven)
        val wakeOff = wake.copy(days = wake.days - DayOfWeek.MONDAY)
        val made = edit(null, wake, Idle, at(20)).state
        val off = edit(wake, wakeOff, made, at(20, 1)).state
        assertEquals("the clock", Idle, shifted(wakeOff, off, 14 * 60, at(20, 2)).state)
        assertEquals("a new usual time", Idle, edit(wakeOff, wakeOff.copy(defaultTime = nine), off, at(20, 2)).state)
        assertEquals("the day back on", nothing(seven), edit(wakeOff, wake, off, at(20, 2)).state)

        val less = fridge.nudged(-15)
        val lessOff = less.copy(days = less.days - DayOfWeek.MONDAY)
        listOf(true to Idle, false to Set(monday, nine)).forEach { (byItself, then) ->
            val gone = shifted(fridge, Set(monday, nine, byItself), -15, at(20, 50)).state
            assertEquals(nothing(LocalTime.of(20, 45), byItself), gone)
            val dayOff = edit(less, lessOff, gone, at(20, 51)).state
            assertEquals("by itself: $byItself", then, shifted(lessOff, dayOff, 15, at(20, 52)).state)
        }
    }

    @Test
    fun `the last ask has gone only at its time, on a day that asks more than once`() {
        val local = { hour: Int, minute: Int -> monday.atTime(hour, minute) }
        assertTrue(pickup.lastAskHasGone(local(16, 30)))
        assertTrue(!pickup.lastAskHasGone(local(16, 29)))
        assertTrue("it asks once", !pickup.copy(askAt = LocalTime.of(17, 0)).lastAskHasGone(local(17, 10)))
        assertTrue("it never asks", !pickup.copy(defaultTime = LocalTime.of(7, 0)).lastAskHasGone(local(17, 0)))
    }

    @Test
    fun `a question put away with its day is asked again when the day comes back`() {
        val off = pickup.copy(days = pickup.days - DayOfWeek.MONDAY)
        val away = edit(pickup, off, Asking(monday, asks = 2), at(10))

        assertTrue(away.effects.contains(AlarmEffect.HideQuestion("pickup")))
        assertEquals(Asking(monday, asks = 1), edit(off, pickup, away.state, at(10, 1)).state)
    }

    private fun mondayAt(time: LocalTime, alarm: DailyAlarm = pickup) =
        alarm.copy(dayTimes = alarm.dayTimes + (DayOfWeek.MONDAY to time))

    @Test
    fun `a new time for today moves today, unless it was moved by hand`() {
        val quarterTo = LocalTime.of(17, 45)
        val expected = mapOf(
            Idle to Done(monday, Outcome.UNANSWERED),
            Asking(monday, asks = 9, last = true) to Asking(monday, asks = 9, last = true),
            Set(monday, halfFive) to Set(monday, quarterTo),
            Set(monday, halfFive, byItself = true) to Set(monday, quarterTo, byItself = true),
            Set(monday, six) to Set(monday, six),
            Done(monday, Outcome.RANG) to Done(monday, Outcome.RANG),
            Done(monday, Outcome.CANCELLED) to Done(monday, Outcome.CANCELLED),
        )
        expected.forEach { (state, then) ->
            assertEquals("$state", then, edit(pickup, mondayAt(quarterTo), state, at(17)).state)
        }
    }

    @Test
    fun `a question that is up is shown again with the new time, without a sound and without counting as an ask`() {
        val quarterTo = LocalTime.of(16, 45)
        val asking = Asking(monday, asks = 2)
        val ways = mapOf(
            "today's time" to edit(pickup, mondayAt(quarterTo), asking, at(9, 30)),
            "the usual time" to edit(pickup, pickup.copy(defaultTime = quarterTo), asking, at(9, 30)),
            "45 less" to edit(pickup, pickup.nudged(-45), asking, at(9, 30), movedBy = Duration.ofMinutes(-45)),
        )
        ways.forEach { (way, result) ->
            val shown = result.effects.single() as AlarmEffect.ShowQuestion
            assertEquals(way, quarterTo, shown.defaultTime)
            assertTrue(way, shown.quietly)
            assertEquals(way, asking, result.state)
        }
    }

    @Test
    fun `a question that is up is left alone when what it says is still true`() {
        val asking = Asking(monday, asks = 2)
        val tuesdayLater = pickup.copy(dayTimes = mapOf(DayOfWeek.TUESDAY to six))
        listOf(pickup.copy(label = "Another name"), tuesdayLater).forEach { after ->
            assertEquals("$after", emptyList<AlarmEffect>(), edit(pickup, after, asking, at(9, 30)).effects)
        }
    }

    @Test
    fun `a new time that comes when the next ask is due is asked once, aloud`() {
        val result = edit(pickup, mondayAt(LocalTime.of(16, 45)), Asking(monday, asks = 1), at(10))

        val shown = result.effects.single() as AlarmEffect.ShowQuestion
        assertEquals(LocalTime.of(16, 45), shown.defaultTime)
        assertTrue("a real ask sounds", !shown.quietly)
    }

    @Test
    fun `a new time for today that has gone ends today, whether it was asked, set or neither`() {
        val four = LocalTime.of(16, 0)
        val expected = mapOf(
            Asking(monday, asks = 9, last = true) to nothing(four),
            Set(monday, halfFive) to nothing(four, byItself = false),
            Set(monday, halfFive, byItself = true) to nothing(four),
            Set(monday, six) to Set(monday, six),
        )
        expected.forEach { (state, then) ->
            assertEquals("$state", then, edit(pickup, mondayAt(four), state, at(17)).state)
        }
        val early = LocalTime.of(6, 45)
        assertEquals("not rung on the spot", nothing(early), edit(pickup, mondayAt(early), Idle, at(7)).state)
    }

    @Test
    fun `the time put back brings today back as it was`() {
        val four = LocalTime.of(16, 0)
        listOf(Set(monday, halfFive), Set(monday, halfFive, byItself = true)).forEach { state ->
            val gone = edit(pickup, mondayAt(four), state, at(17)).state
            assertEquals(state, edit(mondayAt(four), pickup, gone, at(17, 1)).state)
        }
        val asked = edit(pickup, mondayAt(LocalTime.of(9, 0)), Asking(monday, asks = 2), at(10)).state
        val again = edit(mondayAt(LocalTime.of(9, 0)), pickup, asked, at(10, 1)).state
        assertEquals("nobody had answered, so it asks", Asking(monday, asks = 1), again)
    }

    @Test
    fun `another day's time leaves today alone`() {
        val friday = pickup.copy(dayTimes = mapOf(DayOfWeek.FRIDAY to six))

        assertEquals(Set(monday, halfFive), edit(pickup, friday, Set(monday, halfFive), at(17)).state)
    }

    private fun shifted(alarm: DailyAlarm, state: DayState, minutes: Long, now: Instant) =
        edit(alarm, alarm.nudged(minutes), state, now, Duration.ofMinutes(minutes))

    @Test
    fun `fifteen minutes more or less moves today by as much, also one moved by hand`() {
        assertEquals(Set(monday, LocalTime.of(18, 15)), shifted(pickup, Set(monday, six), 15, at(9)).state)
        val reminder = Set(monday, nine, byItself = true)
        assertEquals(reminder.copy(time = LocalTime.of(20, 45)), shifted(fridge, reminder, -15, at(9)).state)
    }

    @Test
    fun `fifteen less by mistake can be taken back`() {
        val now = at(17, 20)
        val less = shifted(pickup, Set(monday, halfFive), -15, now)
        assertEquals(nothing(LocalTime.of(17, 15), byItself = false), less.state)
        assertEquals(at(8, 0, tuesday), less.nextWake)

        assertEquals(Set(monday, halfFive), shifted(pickup.nudged(-15), less.state, 15, now).state)
    }

    @Test
    fun `made just before midnight it still rings that day`() {
        val late = pickup.copy(defaultTime = LocalTime.of(23, 58))
        val made = edit(null, late, Idle, at(23, 55))

        assertEquals(Set(monday, LocalTime.of(23, 58), byItself = true), made.state)
        assertTrue(tick(late, made.state, at(0, 3, tuesday)).effects.any { it is AlarmEffect.Ring })
    }

    @Test
    fun `made just before midnight for just after it rings in the new day`() {
        val early = pickup.copy(defaultTime = LocalTime.of(0, 5))
        val made = edit(null, early, Idle, at(23, 59))
        assertEquals(at(0, 0, tuesday), made.nextWake)

        val set = tick(early, made.state, at(0, 0, tuesday))
        assertEquals(at(0, 5, tuesday), set.nextWake)
        assertTrue(tick(early, set.state, at(0, 5, tuesday)).effects.any { it is AlarmEffect.Ring })
    }

    @Test
    fun `an edit after midnight does not touch a snooze from the evening before`() {
        val snoozed = Snoozed(monday, LocalTime.of(23, 58), at(0, 5, tuesday))
        val late = pickup.copy(defaultTime = LocalTime.of(23, 58))

        val off = edit(late, late.copy(days = late.days - DayOfWeek.TUESDAY), snoozed, at(0, 2, tuesday))

        assertEquals(snoozed, off.state)
    }

    @Test
    fun `on the days the clocks change it is still set for the time on the clock`() {
        val everyDay = pickup.copy(days = DailyAlarm.EVERY_DAY)
        listOf(LocalDate.of(2026, 10, 25), LocalDate.of(2027, 3, 28)).forEach { sunday ->
            val made = edit(null, everyDay, Idle, at(17, 0, sunday))
            assertEquals(Set(sunday, halfFive, byItself = true), made.state)
            assertEquals(at(17, 30, sunday), made.nextWake)
        }
    }

    @Test
    fun `a day stored before this rule counts as chosen, so it still rings`() {
        val stored = """{"pickup":{"type":"set","date":"2026-10-05","time":"17:30"}}"""

        assertEquals(Set(monday, halfFive), AlarmCodec.decodeStates(stored)["pickup"])
    }

    @Test
    fun `how a day came about is stored`() {
        val states = mapOf(
            "a" to Set(monday, halfFive, byItself = true),
            "b" to nothing(halfFive),
            "c" to nothing(halfFive, byItself = false),
        )

        assertEquals(states, AlarmCodec.decodeStates(AlarmCodec.encodeStates(states)))
    }
}
