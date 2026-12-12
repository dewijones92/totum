package com.dewijones92.totum.jobs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class MorningWorkerTest {

    private val london = ZoneId.of("Europe/London")

    private fun untilMorning(now: LocalDateTime) = MorningWorker.untilMorning(now.atZone(london))

    private fun untilNextMorningAfterARun(now: LocalDateTime) =
        MorningWorker.untilNextMorningAfterARun(now.atZone(london))

    private fun firesAt(ranAt: LocalDateTime, armedFor: Duration): ZonedDateTime =
        ranAt.atZone(london).plus(armedFor)

    @Test
    fun `before half past seven the first run is this morning`() {
        val now = LocalDateTime.of(2026, 11, 7, 6, 0)
        assertEquals(Duration.ofMinutes(90), untilMorning(now))
    }

    @Test
    fun `after half past seven the first run is tomorrow morning`() {
        val now = LocalDateTime.of(2026, 11, 7, 8, 30)
        assertEquals(Duration.ofHours(23), untilMorning(now))
    }

    @Test
    fun `exactly half past seven waits a whole day, not zero`() {
        val now = LocalDateTime.of(2026, 11, 7, 7, 30)
        assertEquals(Duration.ofDays(1), untilMorning(now))
    }

    @Test
    fun `after a run the next one is tomorrow at half past seven, however late this one was`() {
        assertEquals(
            Duration.ofMinutes(23 * 60 + 59),
            untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 7, 31)),
        )
        assertEquals(
            Duration.ofMinutes(20 * 60 + 30),
            untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 11, 0)),
        )
        assertEquals(
            Duration.ofMinutes(10 * 60 + 30),
            untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 21, 0)),
        )
    }

    @Test
    fun `the one hour rule is exactly one hour, a second either side`() {
        val atTheLimit = LocalDateTime.of(2026, 11, 7, 6, 30, 0)
        assertEquals(Duration.ofHours(1), untilNextMorningAfterARun(atTheLimit))
        assertEquals(
            Duration.ofHours(1).plusSeconds(1),
            untilNextMorningAfterARun(atTheLimit.minusSeconds(1)),
        )
        assertEquals(
            Duration.ofDays(1).plusHours(1).minusSeconds(1),
            untilNextMorningAfterARun(atTheLimit.plusSeconds(1)),
        )
    }

    @Test
    fun `just before and just after half past seven the first run is a second away or a day less a second`() {
        val half = LocalDateTime.of(2026, 11, 7, 7, 30, 0)
        assertEquals(Duration.ofSeconds(1), untilMorning(half.minusSeconds(1)))
        assertEquals(Duration.ofDays(1).minusSeconds(1), untilMorning(half.plusSeconds(1)))
        assertEquals(Duration.ofMinutes(7 * 60 + 30), untilMorning(half.toLocalDate().atStartOfDay()))
    }

    @Test
    fun `every minute of the day arms a run that lands on half past seven`() {
        val midnight = LocalDateTime.of(2026, 11, 7, 0, 0)
        for (minute in 0 until 24 * 60) {
            val now = midnight.plusMinutes(minute.toLong())

            val first = untilMorning(now)
            val after = untilNextMorningAfterARun(now)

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
    fun `the night the clocks go forward the run still fires at half past seven local time`() {
        val ranAt = LocalDateTime.of(2026, 3, 28, 7, 31)

        val fires = firesAt(ranAt, untilNextMorningAfterARun(ranAt))

        assertEquals(ZonedDateTime.of(2026, 3, 29, 7, 30, 0, 0, london), fires)
    }

    @Test
    fun `the night the clocks go back the run still fires at half past seven local time`() {
        val ranAt = LocalDateTime.of(2026, 10, 24, 7, 31)

        val fires = firesAt(ranAt, untilNextMorningAfterARun(ranAt))

        assertEquals(ZonedDateTime.of(2026, 10, 25, 7, 30, 0, 0, london), fires)
    }

    @Test
    fun `a first run armed on either change night is also at half past seven local time`() {
        val before = LocalDateTime.of(2026, 3, 28, 22, 0)
        val beforeBack = LocalDateTime.of(2026, 10, 24, 22, 0)

        assertEquals(
            ZonedDateTime.of(2026, 3, 29, 7, 30, 0, 0, london),
            firesAt(before, untilMorning(before)),
        )
        assertEquals(
            ZonedDateTime.of(2026, 10, 25, 7, 30, 0, 0, london),
            firesAt(beforeBack, untilMorning(beforeBack)),
        )
    }

    @Test
    fun `a run armed during the repeated hour when the clocks go back still lands on half past seven`() {
        val firstPass = ZonedDateTime.of(2026, 10, 25, 1, 30, 0, 0, london).withEarlierOffsetAtOverlap()
        val secondPass = firstPass.withLaterOffsetAtOverlap()

        listOf(firstPass, secondPass).forEach { now ->
            val fires = now.plus(MorningWorker.untilMorning(now))
            assertEquals("armed at $now", ZonedDateTime.of(2026, 10, 25, 7, 30, 0, 0, london), fires)
        }
    }

    @Test
    fun `a run that came early does not arm a second run for the same morning`() {
        assertEquals(
            Duration.ofMinutes(24 * 60 + 15),
            untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 7, 15)),
        )
        assertEquals(
            Duration.ofMinutes(5 * 60),
            untilNextMorningAfterARun(LocalDateTime.of(2026, 11, 7, 2, 30)),
        )
    }
}
