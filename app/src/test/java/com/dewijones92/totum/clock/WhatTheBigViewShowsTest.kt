package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WhatTheBigViewShowsTest {
    private val now = Reading(1, MINUTE, 1_800_000_000_000)

    private fun running(id: String, leftMs: Long, readyId: String? = null) =
        ClockTimer(id, Face(id), leftMs, TimerState.Running(now, leftMs, leftMs), readyId)

    @Test
    fun `every view is found again from its key, and a key of a later version shows nothing`() {
        listOf(BigOf.Timer("a:b"), BigOf.Ready("meal"), BigOf.Stopwatch, BigOf.Clock).forEach {
            assertEquals(it, BigOf.fromKey(it.key))
        }
        assertNull(BigOf.fromKey(null))
        assertNull(BigOf.fromKey("moonphase"))
    }

    @Test
    fun `a ready-made timer that already runs is shown running, and a deleted one is not shown`() {
        val memory = ClockMemory(timers = listOf(running("a", MINUTE, ReadyTimer.MEAL_ID)))
        assertEquals(BigOf.Timer("a"), memory.shownFor(BigOf.Ready(ReadyTimer.MEAL_ID)))
        assertEquals(BigOf.Ready(ReadyTimer.MEAL_ID), ClockMemory().shownFor(BigOf.Ready(ReadyTimer.MEAL_ID)))
        assertNull(memory.shownFor(BigOf.Ready("gone")))
        assertNull(memory.shownFor(BigOf.Timer("gone")))
    }

    @Test
    fun `a locked clock shows the timer that ends first, or the time when there is none`() {
        val timers = listOf(running("long", 9 * MINUTE), running("short", MINUTE), running("last", 5 * MINUTE))
        val memory = ClockMemory(timers = timers)
        assertEquals(BigOf.Timer("short"), memory.whatTheLockGuards(now))
        assertEquals(BigOf.Clock, ClockMemory().whatTheLockGuards(now))
    }

    @Test
    fun `a locked view stays with what it showed, and goes on to what is there when that is gone`() {
        val memory = ClockMemory(timers = listOf(running("short", MINUTE), running("shown", 9 * MINUTE)))
        assertEquals(BigOf.Timer("shown"), memory.staysWhileLocked(BigOf.Timer("shown"), now))
        assertEquals(BigOf.Stopwatch, memory.staysWhileLocked(BigOf.Stopwatch, now))
        assertEquals(BigOf.Timer("short"), memory.staysWhileLocked(BigOf.Timer("gone"), now))
        assertEquals(BigOf.Clock, ClockMemory().staysWhileLocked(BigOf.Timer("gone"), now))
    }

    @Test
    fun `the digits change as the second does, and never wait for nothing`() {
        assertEquals(250, untilNext(leftMs = 5_250, stepMs = 1_000))
        assertEquals(1_000, untilNext(leftMs = 5_000, stepMs = 1_000))
        assertEquals(1_000, untilNext(leftMs = 0, stepMs = 1_000))
    }
}
