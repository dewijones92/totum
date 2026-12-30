package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatEndedLatelyTest {
    private val clock = Clock()

    private fun past() = clock.memory.past

    private fun timers() = past().filterIsInstance<PastRun.OfTimer>()

    @Test
    fun `an end is kept with how long it took and how long of that was a pause`() {
        clock.start("tea", 10)
        clock.wait(4 * MINUTE)
        clock.ask("tea", TimerAsk.Pause)
        clock.wait(3 * MINUTE)
        clock.ask("tea", TimerAsk.GoOn)
        clock.ask("tea", TimerAsk.Add())
        clock.wait(MINUTE)
        clock.ask("tea", TimerAsk.PauseFor(2 * MINUTE))
        clock.wait(2 * MINUTE)
        clock.wait(6 * MINUTE)
        val run = timers().single()
        assertEquals(Tally(ranMs = 11 * MINUTE, pausedMs = 5 * MINUTE), run.tally)
        assertEquals("tea", run.face.name)
        assertEquals(EndedHow.ON_TIME, run.how)
        assertEquals(clock.now.wallMs, run.endedWallMs)
    }

    @Test
    fun `noticed late, it took no longer than it was`() {
        clock.start("tea", 10)
        clock.wait(25 * MINUTE)
        assertEquals(Tally(ranMs = 10 * MINUTE), timers().single().tally)
        assertEquals(clock.now.wallMs - 15 * MINUTE, timers().single().endedWallMs)
    }

    @Test
    fun `a minute more after the end is the same run, and again is another`() {
        clock.start("tea", 10)
        clock.wait(10 * MINUTE)
        clock.ask("tea", TimerAsk.Add())
        assertTrue(past().isEmpty())
        clock.wait(MINUTE)
        assertEquals(11 * MINUTE, timers().single().tally?.ranMs)
        clock.ask("tea", TimerAsk.Again)
        assertEquals(1, past().size)
        clock.wait(2 * MINUTE)
        clock.ask("tea", TimerAsk.Finish)
        assertEquals(listOf(EndedHow.EARLY, EndedHow.ON_TIME), timers().map { it.how })
        assertEquals(8 * MINUTE, timers().first().spareMs)
        assertEquals(2 * MINUTE, timers().first().tally?.ranMs)
    }

    @Test
    fun `one deleted before its end leaves nothing, one deleted after it stays`() {
        clock.start("gone", 10)
        clock.tell(ClockEvent.Remove("gone"))
        clock.start("over", 1)
        clock.wait(MINUTE)
        clock.tell(ClockEvent.Remove("over"))
        assertEquals(listOf("over"), timers().map { it.face.name })
    }

    @Test
    fun `an end that was noticed days later is not on the page but in the list`() {
        clock.start("tea", 10)
        clock.wait(48 * TimerLengths.HOUR_MS)
        assertTrue(clock.memory.timers.isEmpty())
        assertEquals(listOf("tea"), timers().map { it.face.name })
    }

    @Test
    fun `the last fifty are kept, emptied, and put back in their order`() {
        repeat(55) {
            clock.start("t$it", 1)
            clock.wait(MINUTE)
            clock.tell(ClockEvent.Remove("t$it"))
        }
        assertEquals((54 downTo 5).map { "t$it" }, timers().map { it.face.name })
        val before = past()
        clock.tell(ClockEvent.EmptyPast)
        assertTrue(past().isEmpty())
        clock.start("meanwhile", 1)
        clock.wait(MINUTE)
        clock.tell(ClockEvent.PutBackPast(before))
        assertEquals(listOf("meanwhile") + (54 downTo 6).map { "t$it" }, timers().map { it.face.name })
    }

    @Test
    fun `it is not in the backup`() {
        clock.start("A secret soup", 1)
        clock.wait(MINUTE)
        assertEquals(1, past().size)
        assertTrue("secret" !in ClockCodec.encodeKept(clock.memory))
    }

    @Test
    fun `a run of the stopwatch is kept once, and one that never ran is not`() {
        assertTrue(clock.tell(ClockEvent.KeepStopwatch).refused)
        clock.tell(ClockEvent.OnStopwatch(StopwatchAsk.START))
        listOf(10_000L, 20_000, 60_000).forEach {
            clock.wait(it)
            clock.tell(ClockEvent.OnStopwatch(StopwatchAsk.LAP))
        }
        clock.tell(ClockEvent.OnStopwatch(StopwatchAsk.PAUSE))
        clock.tell(ClockEvent.KeepStopwatch)
        clock.wait(MINUTE)
        assertTrue(clock.tell(ClockEvent.KeepStopwatch).refused)
        val run = past().single() as PastRun.OfStopwatch
        assertEquals(90_000L, run.ranMs)
        assertEquals(listOf(30_000L, 10_000L, 60_000L), listOf(run.averageMs, run.quickestMs, run.slowestMs))
        assertEquals(3, run.laps)
    }

    @Test
    fun `one that ran before this was counted says nothing it does not know`() {
        val old = ClockTimer("old", Face("Old"), 10 * MINUTE, TimerState.Running(clock.now, MINUTE, 10 * MINUTE))
        clock.memory = ClockMemory(timers = listOf(old))
        clock.wait(MINUTE)
        assertNull(timers().single().tally)
    }
}
