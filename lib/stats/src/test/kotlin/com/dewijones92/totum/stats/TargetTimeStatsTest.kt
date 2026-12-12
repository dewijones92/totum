package com.dewijones92.totum.stats

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class TargetTimeStatsTest {

    private val zone = ZoneId.of("Europe/London")
    private val today = LocalDate.parse("2026-12-11")
    private val minute = 60_000L

    private fun time(at: String, target: String, kind: String, minutes: Long) =
        StatEvent.TargetTime(Instant.parse(at).toEpochMilli(), target, kind, minutes * minute)

    @Test
    fun `minutes are added up per target for today and for the last seven days`() {
        val events = listOf(
            time("2026-12-11T19:00:00Z", "Living room TV", "TV", 30),
            time("2026-12-11T21:00:00Z", "Living room TV", "TV", 15),
            time("2026-12-08T19:00:00Z", "Living room TV", "TV", 60),
            time("2026-12-10T18:00:00Z", "Bedroom Chromecast", "CHROMECAST", 20),
        )

        val minutes = targetTime(events, today, zone)

        assertEquals(
            listOf(
                TargetMinutes("Living room TV", "TV", 45 * minute, 105 * minute),
                TargetMinutes("Bedroom Chromecast", "CHROMECAST", 0, 20 * minute),
            ),
            minutes,
        )
    }

    @Test
    fun `time older than seven days and in the future is not counted`() {
        val events = listOf(
            time("2026-12-04T19:00:00Z", "Living room TV", "TV", 50),
            time("2026-12-12T19:00:00Z", "Living room TV", "TV", 50),
        )

        assertEquals(emptyList<TargetMinutes>(), targetTime(events, today, zone))
    }

    @Test
    fun `a target of the same name but another kind is a separate row`() {
        val events = listOf(
            time("2026-12-11T19:00:00Z", "Lounge", "TV", 10),
            time("2026-12-11T19:30:00Z", "Lounge", "CHROMECAST", 5),
        )

        assertEquals(2, targetTime(events, today, zone).size)
    }

    @Test
    fun `no events is an empty list`() {
        assertEquals(emptyList<TargetMinutes>(), targetTime(emptyList(), today, zone))
    }
}
