package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PausingATimerTest {
    private val clock = Clock().apply { start("tea", 10) }

    private fun pauseFor(minutes: Int, id: String = "tea") = clock.ask(id, TimerAsk.PauseFor(minutes * MINUTE))

    @Test
    fun `paused for two minutes it goes on by itself, with a soft sign`() {
        clock.wait(4 * MINUTE)
        pauseFor(2)
        assertEquals(2 * MINUTE, clock.memory.wantsALookInMs(clock.now))
        clock.wait(MINUTE)
        assertEquals(MINUTE, clock.timer("tea").goesOnInMs(clock.now))
        assertEquals(MINUTE, clock.timer("tea").pausedForMs(clock.now))
        assertEquals(6 * MINUTE, clock.left("tea"))
        val step = clock.wait(MINUTE)
        assertEquals(listOf(ClockEffect.SoftSign("tea")), step.effects)
        assertTrue(clock.timer("tea").running)
        assertEquals(6 * MINUTE, clock.left("tea"))
        assertEquals(6 * MINUTE, clock.memory.wantsALookInMs(clock.now))
    }

    @Test
    fun `noticed late, it went on when it should have, and a sign that comes too late is left out`() {
        pauseFor(2)
        val step = clock.wait(5 * MINUTE)
        assertEquals(7 * MINUTE, clock.left("tea"))
        assertEquals(emptyList<ClockEffect>(), step.effects)
        assertEquals(Tally(ranMs = 3 * MINUTE, pausedMs = 2 * MINUTE), clock.timer("tea").talliedAt(clock.now))
    }

    @Test
    fun `it goes on after a restart, and may have ended while the phone was off`() {
        clock.wait(4 * MINUTE)
        pauseFor(5)
        clock.wait(MINUTE)
        clock.tell(ClockEvent.Look, afterARestart(clock.now.wallMs + MINUTE, upForMs = 20_000))
        assertEquals(3 * MINUTE, clock.timer("tea").goesOnInMs(clock.now))
        assertEquals(2 * MINUTE, clock.timer("tea").pausedForMs(clock.now))
        clock.wait(3 * MINUTE)
        assertEquals(6 * MINUTE, clock.left("tea"))
        pauseFor(5)
        clock.tell(ClockEvent.Look, Reading(9, 20_000, clock.now.wallMs + 15 * MINUTE))
        val end = clock.timer("tea").state as TimerState.Ended
        assertEquals(EndedHow.PHONE_WAS_OFF, end.how)
        assertEquals(4 * MINUTE, end.lateMs)
    }

    @Test
    fun `another wall clock changes neither the pause nor what it says`() {
        pauseFor(5)
        clock.wait(MINUTE)
        clock.tell(ClockEvent.Look, clock.now.copy(wallMs = clock.now.wallMs + TimerLengths.HOUR_MS))
        assertEquals(4 * MINUTE, clock.timer("tea").goesOnInMs(clock.now))
        clock.tell(ClockEvent.Look, afterARestart(clock.now.wallMs + MINUTE, upForMs = 20_000))
        assertEquals(3 * MINUTE, clock.timer("tea").goesOnInMs(clock.now))
    }

    @Test
    fun `pausing once more takes the time away, and another time counts from now`() {
        pauseFor(2)
        clock.wait(MINUTE)
        pauseFor(2)
        assertEquals(2 * MINUTE, clock.timer("tea").goesOnInMs(clock.now))
        clock.ask("tea", TimerAsk.Pause)
        assertNull(clock.timer("tea").goesOnInMs(clock.now))
        assertNull(clock.memory.wantsALookInMs(clock.now))
        clock.wait(30 * MINUTE)
        assertEquals(31 * MINUTE, clock.timer("tea").pausedForMs(clock.now))
        assertFalse(clock.timer("tea").running)
    }

    @Test
    fun `the alarm is for whatever comes first, an end or a going on`() {
        clock.start("egg", 5)
        pauseFor(7)
        assertEquals(5 * MINUTE, clock.memory.wantsALookInMs(clock.now))
        pauseFor(3)
        assertEquals(3 * MINUTE, clock.memory.wantsALookInMs(clock.now))
    }

    @Test
    fun `go on all wakes only those that pause all put to sleep`() {
        listOf("egg", "bread", "nap").forEach { clock.start(it, 20) }
        clock.ask("egg", TimerAsk.Pause)
        pauseFor(30, "nap")
        assertTrue(clock.memory.mayPauseAll)
        assertFalse(clock.memory.mayGoOnAll)
        clock.tell(ClockEvent.PauseAll)
        assertFalse(clock.memory.mayPauseAll)
        assertTrue(clock.memory.mayGoOnAll)
        clock.wait(3 * MINUTE)
        clock.tell(ClockEvent.GoOnAll)
        assertEquals(listOf("tea", "bread"), clock.memory.timers.filter { it.running }.map { it.id })
        assertEquals(10 * MINUTE, clock.left("tea"))
        assertEquals(27 * MINUTE, clock.timer("nap").goesOnInMs(clock.now))
        assertFalse(clock.memory.mayGoOnAll)
    }

    @Test
    fun `one that somebody woke and paused again is no longer asleep with all`() {
        clock.start("egg", 20)
        clock.tell(ClockEvent.PauseAll)
        clock.ask("tea", TimerAsk.GoOn)
        clock.ask("tea", TimerAsk.Pause)
        clock.tell(ClockEvent.GoOnAll)
        assertEquals(listOf("egg"), clock.memory.timers.filter { it.running }.map { it.id })
    }

    @Test
    fun `one timer needs no button for all`() {
        assertFalse(clock.memory.mayPauseAll)
        clock.start("egg", 1)
        assertTrue(clock.memory.mayPauseAll)
        clock.wait(MINUTE)
        assertFalse(clock.memory.mayPauseAll)
    }
}
