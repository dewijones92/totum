package com.dewijones92.totum.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ATimerCountsRealTimeTest {
    private val clock = Clock().apply { start("meal", 20) }

    private fun sounded() = clock.last.effects == listOf(ClockEffect.Sound("meal"))

    @Test
    fun `it ends on time, once, and sounds`() {
        clock.wait(20 * MINUTE - 1)
        assertEquals(1L, clock.left("meal"))
        assertTrue(clock.last.effects.isEmpty())

        clock.wait(1)
        assertEquals(EndedHow.ON_TIME, (clock.timer("meal").state as TimerState.Ended).how)
        assertTrue(sounded())

        clock.wait(MINUTE)
        assertTrue(clock.last.effects.isEmpty())
        assertEquals(MINUTE, (clock.timer("meal").state as TimerState.Ended).sinceMs(clock.now))
    }

    @Test
    fun `putting the phone's clock forward or back changes nothing`() {
        for (moved in listOf(3 * TimerLengths.HOUR_MS, -3 * TimerLengths.HOUR_MS)) {
            val clock = Clock().apply { start("meal", 20) }
            clock.wait(5 * MINUTE)
            val now = clock.now.copy(wallMs = clock.now.wallMs + moved)
            clock.tell(ClockEvent.Look, now)
            assertEquals(15 * MINUTE, clock.left("meal"))
            clock.wait(15 * MINUTE)
            assertTrue(clock.timer("meal").ended)
        }
    }

    @Test
    fun `after a clock change and then a restart, the new time of day is what counts`() {
        val hour = TimerLengths.HOUR_MS
        clock.wait(5 * MINUTE)
        clock.tell(ClockEvent.Look, clock.now.copy(wallMs = clock.now.wallMs + hour))
        val changedAt = clock.now.wallMs
        clock.tell(ClockEvent.Look, afterARestart(changedAt + 2 * MINUTE, upForMs = MINUTE))
        assertEquals(13 * MINUTE, clock.left("meal"))
    }

    @Test
    fun `it goes on over a restart of the phone`() {
        clock.wait(5 * MINUTE)
        val off = clock.now.wallMs
        clock.tell(ClockEvent.Look, afterARestart(off + 3 * MINUTE, upForMs = MINUTE))
        assertEquals(12 * MINUTE, clock.left("meal"))
        clock.wait(12 * MINUTE)
        assertEquals(EndedHow.ON_TIME, (clock.timer("meal").state as TimerState.Ended).how)
    }

    @Test
    fun `one that ended while the phone was off says so and when`() {
        val started = clock.now.wallMs
        clock.tell(ClockEvent.Look, afterARestart(started + 25 * MINUTE, upForMs = 2 * MINUTE))
        val end = clock.timer("meal").state as TimerState.Ended
        assertEquals(EndedHow.PHONE_WAS_OFF, end.how)
        assertEquals(started + 20 * MINUTE, end.dueWallMs)
        assertTrue("five minutes ago is worth a sound", sounded())
    }

    @Test
    fun `one that ended before the first unlock is late, not off`() {
        val started = clock.now.wallMs
        clock.tell(ClockEvent.Look, afterARestart(started + 25 * MINUTE, upForMs = 10 * MINUTE))
        assertEquals(EndedHow.LATE, (clock.timer("meal").state as TimerState.Ended).how)
    }

    @Test
    fun `something long past makes no sound`() {
        clock.tell(ClockEvent.Look, afterARestart(clock.now.wallMs + 3 * TimerLengths.HOUR_MS, upForMs = MINUTE))
        assertTrue(clock.timer("meal").ended)
        assertTrue(clock.last.effects.isEmpty())
    }

    @Test
    fun `an ended one goes by itself after a day`() {
        clock.wait(20 * MINUTE)
        clock.wait(TimerLengths.HOUR_MS)
        assertTrue(clock.timer("meal").ended)
        clock.wait(24 * TimerLengths.HOUR_MS)
        assertNull(clock.memory.timer("meal"))
    }
}
