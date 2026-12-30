package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AskingATimerTest {
    private val clock = Clock().apply { start("tea", 10) }

    @Test
    fun `paused it stands still, also over a restart, and goes on from there`() {
        clock.wait(4 * MINUTE)
        clock.ask("tea", TimerAsk.Pause)
        clock.wait(30 * MINUTE)
        clock.tell(ClockEvent.Look, afterARestart(clock.now.wallMs + MINUTE, upForMs = MINUTE))
        assertEquals(6 * MINUTE, clock.left("tea"))
        assertNull(clock.memory.wantsALookInMs(clock.now))
        clock.ask("tea", TimerAsk.GoOn)
        clock.wait(6 * MINUTE)
        assertTrue(clock.timer("tea").ended)
    }

    @Test
    fun `a minute more keeps the disc within its edge`() {
        clock.ask("tea", TimerAsk.Add())
        assertEquals(11 * MINUTE, clock.left("tea"))
        assertEquals(1f, clock.timer("tea").fraction(clock.now), 0f)
    }

    @Test
    fun `it can be set to any time left, running or paused`() {
        clock.wait(5 * MINUTE)
        clock.ask("tea", TimerAsk.SetTo(2 * MINUTE))
        assertEquals(2 * MINUTE, clock.left("tea"))
        assertEquals(0.2f, clock.timer("tea").fraction(clock.now), 0.001f)
        clock.ask("tea", TimerAsk.Pause)
        clock.ask("tea", TimerAsk.SetTo(25 * MINUTE))
        assertEquals(25 * MINUTE, clock.left("tea"))
        assertEquals(1f, clock.timer("tea").fraction(clock.now), 0f)
    }

    @Test
    fun `again starts with the length it was made with`() {
        clock.ask("tea", TimerAsk.Add(5 * MINUTE))
        clock.wait(15 * MINUTE)
        val step = clock.ask("tea", TimerAsk.Again)
        assertEquals(10 * MINUTE, clock.left("tea"))
        assertEquals(listOf(ClockEffect.Hush("tea")), step.effects)
    }

    @Test
    fun `a minute more after the end is one minute, and the sound stops`() {
        clock.wait(10 * MINUTE)
        val step = clock.ask("tea", TimerAsk.Add())
        assertEquals(MINUTE, clock.left("tea"))
        assertEquals(1f, clock.timer("tea").fraction(clock.now), 0f)
        assertEquals(listOf(ClockEffect.Hush("tea")), step.effects)
    }

    @Test
    fun `pausing one whose time is up ends it instead`() {
        val later = clock.now.copy(elapsedMs = clock.now.elapsedMs + 10 * MINUTE)
        val step = clock.ask("tea", TimerAsk.Pause, later)
        assertTrue(clock.timer("tea").ended)
        assertEquals(listOf(ClockEffect.Sound("tea")), step.effects)
    }

    @Test
    fun `several run side by side and two that end together both sound`() {
        clock.start("egg", 10)
        clock.start("bread", 45)
        assertEquals(10 * MINUTE, clock.memory.wantsALookInMs(clock.now))
        val step = clock.wait(10 * MINUTE)
        assertEquals(listOf(ClockEffect.Sound("tea"), ClockEffect.Sound("egg")), step.effects)
        assertEquals(35 * MINUTE, clock.memory.wantsALookInMs(clock.now))
    }

    @Test
    fun `deleted by mistake it comes back with the time that has gone since`() {
        val deleted = clock.timer("tea")
        clock.tell(ClockEvent.Remove("tea"))
        assertNull(clock.memory.timer("tea"))
        clock.wait(MINUTE)
        clock.tell(ClockEvent.PutBack(deleted))
        assertEquals(9 * MINUTE, clock.left("tea"))
        assertTrue(clock.tell(ClockEvent.PutBack(deleted)).refused)
    }

    @Test
    fun `too long, too short and too many are refused`() {
        fun start(id: String, ms: Long) = clock.tell(ClockEvent.StartNew(id, Face(), ms))
        assertTrue(start("none", 0).refused)
        assertTrue(start("days", 25 * TimerLengths.HOUR_MS).refused)
        assertTrue(start("tea", MINUTE).refused)
        (2..ClockMachine.MOST_TIMERS).forEach { assertFalse(start("n$it", MINUTE).refused) }
        assertTrue(start("one more", MINUTE).refused)
        assertEquals(ClockMachine.MOST_TIMERS, clock.memory.timers.size)
        assertTrue(clock.ask("unknown", TimerAsk.Pause).refused)
    }

    @Test
    fun `quiet stops the sound and leaves the end on the screen`() {
        val clock = Clock()
        clock.start("quiet", 1)
        clock.wait(MINUTE)
        val step = clock.tell(ClockEvent.Quiet("quiet"))
        assertEquals(listOf(ClockEffect.Hush("quiet")), step.effects)
        assertTrue(clock.timer("quiet").ended)
    }
}
