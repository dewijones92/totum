package com.dewijones92.totum.ui.stats

import com.dewijones92.totum.stats.Period
import com.dewijones92.totum.stats.bars
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale

class StatsSpokenTest {
    private val now = Instant.parse("2026-12-24T21:00:00Z")

    private fun lastBarOf(period: Period): String =
        spokenBarName(bars(emptyList(), period, now, ZoneOffset.UTC).last().key, Locale.UK)

    @Test
    fun `every period's bars have a name worth hearing`() {
        assertEquals("23:00", lastBarOf(Period.DAY))
        assertEquals("Thursday 24 December", lastBarOf(Period.WEEK))
        assertEquals("Thursday 24 December", lastBarOf(Period.MONTH))
        assertEquals("December 2026", lastBarOf(Period.YEAR))
        assertEquals("December 2026", lastBarOf(Period.ALL))
    }

    @Test
    fun `the busiest hour is the one with the most, and an empty day has none`() {
        assertEquals(8, busiestHour(List(24) { if (it == 8) 90L else if (it == 18) 40L else 0L }))
        assertNull(busiestHour(List(24) { 0L }))
    }
}
