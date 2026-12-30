package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatTheFirstVersionKeptTest {
    private val text = requireNotNull(javaClass.getResource("/clock-memory-of-the-first-version.json")).readText()
    private val clock = Clock(ClockCodec.decode(text), at(MINUTE))

    @Test
    fun `timers that ran as the app was updated go on, stand still and stay over`() {
        clock.wait(5 * MINUTE)
        assertEquals(10 * MINUTE, clock.left("runs"))
        assertEquals(4 * MINUTE, clock.left("stands"))
        assertNull(clock.timer("stands").pausedForMs(clock.now))
        assertTrue(clock.timer("over").ended)
        assertEquals(emptyList<PastRun>(), clock.memory.past)
        clock.wait(10 * MINUTE)
        assertTrue(clock.timer("runs").ended)
        assertEquals(listOf("Meal" to null), clock.memory.past.map { (it as PastRun.OfTimer).face.name to it.tally })
    }

    @Test
    fun `an old paused timer goes on, and can be paused for a while`() {
        clock.ask("stands", TimerAsk.PauseFor(2 * MINUTE))
        clock.wait(2 * MINUTE)
        assertTrue(clock.timer("stands").running)
        clock.ask("stands", TimerAsk.Pause)
        clock.ask("stands", TimerAsk.GoOn)
        assertEquals(4 * MINUTE, clock.left("stands"))
    }

    @Test
    fun `the stopwatch, ready-made timers, lengths and choices are as they were`() {
        assertEquals(5_000L, clock.memory.stopwatch.ranMs(clock.now))
        assertEquals(listOf(1_000L, 3_000L), clock.memory.stopwatch.laps.map { it.lengthMs })
        assertEquals(listOf(ReadyTimer.MEAL.copy(lengthMs = 25 * MINUTE)), clock.memory.ready)
        assertEquals(listOf(20 * MINUTE, MINUTE), clock.memory.recentLengthsMs)
        assertEquals(ClockChoices(dim = true), clock.memory.choices)
    }
}
