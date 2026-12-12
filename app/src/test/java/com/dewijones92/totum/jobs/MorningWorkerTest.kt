package com.dewijones92.totum.jobs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

class MorningWorkerTest {

    @Test
    fun `before half past seven the first run is this morning`() {
        val now = LocalDateTime.of(2026, 11, 7, 6, 0)
        assertEquals(Duration.ofMinutes(90), MorningWorker.untilMorning(now))
    }

    @Test
    fun `after half past seven the first run is tomorrow morning`() {
        val now = LocalDateTime.of(2026, 11, 7, 8, 30)
        assertEquals(Duration.ofHours(23), MorningWorker.untilMorning(now))
    }

    @Test
    fun `exactly half past seven waits a whole day, not zero`() {
        val now = LocalDateTime.of(2026, 11, 7, 7, 30)
        assertEquals(Duration.ofDays(1), MorningWorker.untilMorning(now))
    }

    @Test
    fun `after a run the next one is tomorrow at half past seven, however late this one was`() {
        assertEquals(
            Duration.ofMinutes(23 * 60 + 59),
            MorningWorker.untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 7, 31)),
        )
        assertEquals(
            Duration.ofMinutes(20 * 60 + 30),
            MorningWorker.untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 11, 0)),
        )
        assertEquals(
            Duration.ofMinutes(10 * 60 + 30),
            MorningWorker.untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 21, 0)),
        )
    }

    @Test
    fun `the one hour rule is exactly one hour, a second either side`() {
        val atTheLimit = LocalDateTime.of(2026, 11, 7, 6, 30, 0)
        assertEquals(Duration.ofHours(1), MorningWorker.untilNextMorningAfterARun(atTheLimit))
        assertEquals(
            Duration.ofHours(1).plusSeconds(1),
            MorningWorker.untilNextMorningAfterARun(atTheLimit.minusSeconds(1)),
        )
        assertEquals(
            Duration.ofDays(1).plusHours(1).minusSeconds(1),
            MorningWorker.untilNextMorningAfterARun(atTheLimit.plusSeconds(1)),
        )
    }

    @Test
    fun `just before and just after half past seven the first run is a second away or a day less a second`() {
        val half = LocalDateTime.of(2026, 11, 7, 7, 30, 0)
        assertEquals(Duration.ofSeconds(1), MorningWorker.untilMorning(half.minusSeconds(1)))
        assertEquals(Duration.ofDays(1).minusSeconds(1), MorningWorker.untilMorning(half.plusSeconds(1)))
        assertEquals(Duration.ofMinutes(7 * 60 + 30), MorningWorker.untilMorning(half.toLocalDate().atStartOfDay()))
    }

    @Test
    fun `every minute of the day arms a run that lands on half past seven`() {
        val midnight = LocalDateTime.of(2026, 11, 7, 0, 0)
        for (minute in 0 until 24 * 60) {
            val now = midnight.plusMinutes(minute.toLong())

            val first = MorningWorker.untilMorning(now)
            val after = MorningWorker.untilNextMorningAfterARun(now)

            assertEquals("first run from $now", LocalTime.of(7, 30), now.plus(first).toLocalTime())
            assertEquals("re-armed run from $now", LocalTime.of(7, 30), now.plus(after).toLocalTime())
            assertTrue(
                "first run from $now is ahead and within a day: $first",
                first > Duration.ZERO && first <= Duration.ofDays(1)
            )
            assertTrue("re-armed run from $now is at least an hour away: $after", after >= Duration.ofHours(1))
            assertTrue("re-armed run from $now is within a day and an hour: $after", after <= Duration.ofHours(25))
        }
    }

    @Test
    fun `a run that came early does not arm a second run for the same morning`() {
        assertEquals(
            Duration.ofMinutes(24 * 60 + 15),
            MorningWorker.untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 7, 15)),
        )
        assertEquals(
            Duration.ofMinutes(5 * 60),
            MorningWorker.untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 2, 30)),
        )
    }
}
