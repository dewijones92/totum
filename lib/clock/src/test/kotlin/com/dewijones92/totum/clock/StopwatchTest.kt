package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StopwatchTest {
    private val clock = Clock()
    private val watch get() = clock.memory.stopwatch

    private fun ask(ask: StopwatchAsk) = clock.tell(ClockEvent.OnStopwatch(ask))

    @Test
    fun `it counts while running, stands still when paused and goes on`() {
        ask(StopwatchAsk.START)
        clock.wait(61_500)
        assertEquals("1:01.5", stopwatchDigits(watch.ranMs(clock.now)))
        ask(StopwatchAsk.PAUSE)
        clock.wait(MINUTE)
        ask(StopwatchAsk.START)
        ask(StopwatchAsk.START)
        clock.wait(1_000)
        assertEquals(62_500L, watch.ranMs(clock.now))
        ask(StopwatchAsk.RESET)
        assertEquals(Stopwatch(), watch)
    }

    @Test
    fun `laps say how long each was, and can be sent as text`() {
        ask(StopwatchAsk.LAP)
        assertTrue(watch.laps.isEmpty())
        ask(StopwatchAsk.START)
        clock.wait(10_000)
        ask(StopwatchAsk.LAP)
        clock.wait(5_500)
        ask(StopwatchAsk.LAP)
        assertEquals(listOf(Lap(1, 10_000, 10_000), Lap(2, 5_500, 15_500)), watch.laps)
        assertEquals("1. 0:10.0 (0:10.0)\n2. 0:05.5 (0:15.5)\n= 0:15.5", lapsAsText(watch, clock.now))
    }

    @Test
    fun `a new time of day changes nothing, a restart counts on and is told`() {
        ask(StopwatchAsk.START)
        clock.tell(ClockEvent.Look, clock.now.copy(wallMs = clock.now.wallMs + TimerLengths.HOUR_MS))
        clock.wait(MINUTE)
        assertEquals(MINUTE, watch.ranMs(clock.now))
        assertFalse(watch.overARestart)
        clock.tell(ClockEvent.Look, afterARestart(clock.now.wallMs + MINUTE, upForMs = 1_000))
        assertEquals(2 * MINUTE, watch.ranMs(clock.now))
        assertTrue(watch.overARestart)
    }
}
