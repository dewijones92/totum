package com.dewijones92.totum.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class PlayQualityStatsTest {

    private val zone = ZoneId.of("Europe/London")
    private val today = LocalDate.parse("2026-12-11")
    private val minute = 60_000L

    private fun at(text: String) = Instant.parse(text).toEpochMilli()

    private fun play(
        time: String,
        startMs: Long? = 1_000,
        stalls: Int = 0,
        bufferingMs: Long = 0,
        played: Int? = 1080,
        remembered: Int? = 1080,
    ) = StatEvent.PlayQuality(
        at = at(time),
        playId = "p@$time",
        itemId = "abcdefghijk",
        startMs = startMs,
        stalls = stalls,
        bufferingMs = bufferingMs,
        playedHeight = played,
        rememberedHeight = remembered,
    )

    @Test
    fun `a day reports its plays, stalls, buffering and the median start`() {
        val events = listOf(
            play("2026-12-11T09:00:00Z", startMs = 1_000, stalls = 1, bufferingMs = 4_000),
            play("2026-12-11T10:00:00Z", startMs = 3_000, stalls = 2, bufferingMs = 6_000),
            play("2026-12-11T11:00:00Z", startMs = 9_000),
        )

        val day = playQuality(events, today, 7, zone).single()

        assertEquals(today, day.day)
        assertEquals(3, day.plays)
        assertEquals(3, day.stalls)
        assertEquals(10_000L, day.bufferingMs)
        assertEquals(3_000L, day.medianStartMs)
    }

    @Test
    fun `an even number of starts takes the middle of the two`() {
        val events = listOf(
            play("2026-12-11T09:00:00Z", startMs = 1_000),
            play("2026-12-11T10:00:00Z", startMs = 4_000),
        )

        assertEquals(2_500L, playQuality(events, today, 7, zone).single().medianStartMs)
    }

    @Test
    fun `a play that never started counts as a play but has no start time`() {
        val events = listOf(
            play("2026-12-11T09:00:00Z", startMs = null, played = null),
            play("2026-12-11T10:00:00Z", startMs = 2_000),
        )

        val day = playQuality(events, today, 7, zone).single()

        assertEquals(2, day.plays)
        assertEquals(1, day.neverStarted)
        assertEquals(2_000L, day.medianStartMs)
    }

    @Test
    fun `the share at or above the remembered quality counts only plays that know both heights`() {
        val events = listOf(
            play("2026-12-11T09:00:00Z", played = 1080, remembered = 1080),
            play("2026-12-11T10:00:00Z", played = 720, remembered = 1080),
            play("2026-12-11T11:00:00Z", played = 1440, remembered = 1080),
            play("2026-12-11T12:00:00Z", played = null, remembered = 1080),
            play("2026-12-11T13:00:00Z", played = 480, remembered = null),
        )

        val day = playQuality(events, today, 7, zone).single()

        assertEquals(2, day.atOrAboveRemembered)
        assertEquals(3, day.withBothHeights)
    }

    @Test
    fun `time spent weak is added up per day and a span over midnight is split at local midnight`() {
        val events = listOf(
            StatEvent.LinkWeak(at("2026-12-11T08:00:00Z"), 10 * minute),
            StatEvent.LinkWeak(at("2026-12-11T23:50:00Z"), 30 * minute),
        )

        val days = playQuality(events, today.plusDays(1), 7, zone).associateBy { it.day }

        assertEquals(10 * minute + 10 * minute, days.getValue(today).weakMs)
        assertEquals(20 * minute, days.getValue(today.plusDays(1)).weakMs)
    }

    @Test
    fun `days with nothing recorded are left out, newest first, and the window is the last days only`() {
        val events = listOf(
            play("2026-12-09T09:00:00Z"),
            play("2026-12-11T09:00:00Z"),
            play("2026-11-01T09:00:00Z"),
        )

        val days = playQuality(events, today, 7, zone)

        assertEquals(listOf(today, today.minusDays(2)), days.map { it.day })
    }

    @Test
    fun `no events at all is an empty list and no median`() {
        assertEquals(emptyList<DayQuality>(), playQuality(emptyList(), today, 7, zone))
        assertNull(median(emptyList()))
    }

    @Test
    fun `the new events survive the log codec`() {
        val events = listOf(
            play("2026-12-11T09:00:00Z", stalls = 2),
            StatEvent.LinkWeak(at("2026-12-11T08:00:00Z"), 5 * minute),
            StatEvent.TargetTime(at("2026-12-11T20:00:00Z"), "Living room TV", "TV", 12 * minute),
        )

        val decoded = StatsCodec.read(events.map(StatsCodec::line).asSequence())

        assertEquals(events, decoded.events)
        assertEquals(0, decoded.unreadable)
    }
}
