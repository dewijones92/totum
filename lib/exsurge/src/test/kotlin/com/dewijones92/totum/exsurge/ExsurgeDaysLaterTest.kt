package com.dewijones92.totum.exsurge

import com.dewijones92.totum.exsurge.ExsurgeState.Sitting
import com.dewijones92.totum.exsurge.ExsurgeState.Snoozed
import com.dewijones92.totum.exsurge.ExsurgeState.Summoned
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ExsurgeDaysLaterTest {

    private val zone = ZoneId.of("Europe/London")
    private val mondayTen = ZonedDateTime.of(2026, 10, 5, 10, 0, 0, 0, zone).toInstant()
    private val on = ExsurgeSettings(enabled = true, stepAwareClock = true)
    private val context = ExsurgeContext(on, zone, stepsAvailable = true)

    private fun apply(memory: ExsurgeMemory, event: ExsurgeEvent, at: Instant, ctx: ExsurgeContext = context) =
        ExsurgeMachine.apply(memory, event, at, ctx)

    private fun sitting(since: Instant) = ExsurgeMemory(Sitting(since), nextSummonsId = 7)

    private fun Instant.plusMinutes(minutes: Long) = plus(Duration.ofMinutes(minutes))

    private val fridayTenToSix = ZonedDateTime.of(2026, 10, 2, 17, 50, 0, 0, zone).toInstant()

    @Test
    fun `a sitting from friday is a new clock on monday, not a summons`() {
        val result = apply(sitting(fridayTenToSix), ExsurgeEvent.Tick, mondayTen)
        assertEquals(Sitting(mondayTen), result.memory.state)
        assertTrue(result.effects.isEmpty())
    }

    @Test
    fun `a snooze from friday is dropped on monday and not counted`() {
        val snoozed = ExsurgeMemory(Snoozed(Summons(7, fridayTenToSix, 1), fridayTenToSix.plusMinutes(5)))
        val result = apply(snoozed, ExsurgeEvent.Tick, mondayTen)
        assertEquals(Sitting(mondayTen), result.memory.state)
        assertTrue(result.effects.isEmpty())
    }

    @Test
    fun `a one-off from friday night does not summon once monday's hours begin`() {
        val fridayNight = ZonedDateTime.of(2026, 10, 2, 20, 0, 0, 0, zone).toInstant()
        val result = apply(ExsurgeMemory(Sitting(fridayNight, oneOff = true)), ExsurgeEvent.Tick, mondayTen)
        assertEquals(Sitting(mondayTen), result.memory.state)
        assertTrue(result.effects.isEmpty())
    }

    @Test
    fun `a one-off due just after nine still summons`() {
        val early = ZonedDateTime.of(2026, 10, 5, 8, 50, 0, 0, zone).toInstant()
        val result = apply(ExsurgeMemory(Sitting(early, oneOff = true)), ExsurgeEvent.Tick, early.plusMinutes(30))
        assertTrue(result.memory.state is Summoned)
    }

    @Test
    fun `a snooze in hours that run past midnight still comes back`() {
        val allDay = context.copy(settings = on.copy(startMinuteOfDay = 0, endMinuteOfDay = 24 * 60))
        val lateMonday = ZonedDateTime.of(2026, 10, 5, 23, 58, 0, 0, zone).toInstant()
        val snoozed = ExsurgeMemory(Snoozed(Summons(7, lateMonday, 1), lateMonday.plusMinutes(5)))
        val result = apply(snoozed, ExsurgeEvent.Tick, lateMonday.plusMinutes(5), allDay)
        assertTrue(result.memory.state is Summoned)
    }
}
