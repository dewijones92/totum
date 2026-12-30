package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class InChargeOfATimerTest {
    private val clock = Clock().apply { start("tea", 10) }

    @Test
    fun `a minute less stops at five seconds and never ends a timer`() {
        clock.ask("tea", TimerAsk.Take())
        assertEquals(9 * MINUTE, clock.left("tea"))
        clock.ask("tea", TimerAsk.Take(30 * MINUTE))
        assertEquals(5_000L, clock.left("tea"))
        clock.wait(2_000)
        val step = clock.ask("tea", TimerAsk.Take())
        assertEquals(3_000L, clock.left("tea"))
        assertEquals(emptyList<ClockEffect>(), step.effects)
        clock.wait(3_000)
        assertTrue(clock.timer("tea").ended)
        clock.ask("tea", TimerAsk.Take())
        assertTrue(clock.timer("tea").ended)
    }

    @Test
    fun `a paused one can lose and gain minutes and stays paused as long as it was`() {
        clock.ask("tea", TimerAsk.PauseFor(4 * MINUTE))
        clock.wait(MINUTE)
        clock.ask("tea", TimerAsk.Take())
        clock.ask("tea", TimerAsk.Add(5 * MINUTE))
        assertEquals(14 * MINUTE, clock.left("tea"))
        assertEquals(3 * MINUTE, clock.timer("tea").goesOnInMs(clock.now))
    }

    @Test
    fun `finished early says what was to spare and makes no sound`() {
        clock.wait(3 * MINUTE + 40_000)
        val step = clock.ask("tea", TimerAsk.Finish)
        val end = clock.timer("tea").state as TimerState.Ended
        assertEquals(EndedHow.EARLY, end.how)
        assertEquals(6 * MINUTE + 20_000, end.spareMs)
        assertEquals(emptyList<ClockEffect>(), step.effects)
        assertEquals(clock.now.wallMs, end.dueWallMs)
        clock.wait(2 * MINUTE)
        assertEquals(2 * MINUTE, clock.timer("tea").endedAgoMs(clock.now))
    }

    @Test
    fun `finished early while it is paused, and not once it has ended`() {
        clock.ask("tea", TimerAsk.Pause)
        clock.wait(MINUTE)
        clock.ask("tea", TimerAsk.Finish)
        assertEquals(EndedHow.EARLY, (clock.timer("tea").state as TimerState.Ended).how)
        clock.start("egg", 1)
        clock.wait(MINUTE)
        clock.ask("egg", TimerAsk.Finish)
        assertEquals(EndedHow.ON_TIME, (clock.timer("egg").state as TimerState.Ended).how)
    }

    @Test
    fun `until half past six is the next half past six`() {
        val zone = ZoneId.of("UTC")
        val now = ZonedDateTime.of(2027, 3, 10, 18, 0, 0, 0, zone)
        val at = LocalTime.of(18, 30)
        assertEquals(UntilATime(30 * MINUTE, tomorrow = false), UntilATime.next(at, now))
        assertEquals(UntilATime(24 * TimerLengths.HOUR_MS, tomorrow = true), UntilATime.next(at, now.withMinute(30)))
        val gone = now.withHour(19).withMinute(30)
        assertEquals(UntilATime(23 * TimerLengths.HOUR_MS, tomorrow = true), UntilATime.next(at, gone))
    }

    @Test
    fun `over a night on which the clocks change it is the true number of hours`() {
        val zone = ZoneId.of("Europe/Paris")
        val spring = ZonedDateTime.of(2027, 3, 27, 22, 0, 0, 0, zone)
        assertEquals(8 * TimerLengths.HOUR_MS, UntilATime.next(LocalTime.of(7, 0), spring).lengthMs)
        val autumn = ZonedDateTime.of(2027, 10, 30, 22, 0, 0, 0, zone)
        assertEquals(10 * TimerLengths.HOUR_MS, UntilATime.next(LocalTime.of(7, 0), autumn).lengthMs)
        val firstTwoThirty = ZonedDateTime.of(2027, 10, 31, 2, 30, 0, 0, zone)
        val again = UntilATime.next(LocalTime.of(2, 45), firstTwoThirty.withLaterOffsetAtOverlap())
        assertEquals(UntilATime(15 * MINUTE, tomorrow = false), again)
    }

    @Test
    fun `an odd length until a time is not offered again as a quick one`() {
        clock.tell(ClockEvent.StartNew("bus", Face(), 47 * MINUTE + 13_000, untilATime = true))
        assertEquals(listOf(10 * MINUTE), clock.memory.recentLengthsMs)
        assertFalse(clock.last.refused)
    }
}
