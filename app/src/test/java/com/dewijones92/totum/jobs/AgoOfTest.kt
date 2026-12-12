package com.dewijones92.totum.jobs

import org.junit.Assert.assertEquals
import org.junit.Test

class AgoOfTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val day = 24 * hour

    private fun ago(elapsedMs: Long) = agoOf(thenMs = 10_000_000, nowMs = 10_000_000 + elapsedMs)

    @Test
    fun `under a minute is just now, including 59 seconds and 999 milliseconds`() {
        assertEquals(Ago.JustNow, ago(0))
        assertEquals(Ago.JustNow, ago(59_000))
        assertEquals(Ago.JustNow, ago(minute - 1))
    }

    @Test
    fun `a minute to 59 minutes is counted in minutes`() {
        assertEquals(Ago.Minutes(1), ago(minute))
        assertEquals(Ago.Minutes(59), ago(59 * minute))
        assertEquals(Ago.Minutes(59), ago(hour - 1))
    }

    @Test
    fun `an hour to 23 hours is counted in whole hours, rounding down`() {
        assertEquals(Ago.Hours(1), ago(hour))
        assertEquals(Ago.Hours(1), ago(hour + 59 * minute))
        assertEquals(Ago.Hours(23), ago(23 * hour))
        assertEquals(Ago.Hours(23), ago(day - 1))
    }

    @Test
    fun `a day or more is counted in whole days, rounding down`() {
        assertEquals(Ago.Days(1), ago(day))
        assertEquals(Ago.Days(1), ago(2 * day - 1))
        assertEquals(Ago.Days(2), ago(2 * day))
        assertEquals(Ago.Days(30), ago(30 * day + 5 * hour))
    }

    @Test
    fun `a time in the future reads as just now rather than a negative count`() {
        assertEquals(Ago.JustNow, agoOf(thenMs = 5_000_000, nowMs = 1_000))
    }
}
