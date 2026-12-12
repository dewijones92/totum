package com.dewijones92.totum.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant

class FeedDatesTest {

    private val noon = Instant.parse("2026-12-08T12:00:00Z")

    @Test
    fun `the machine dates every parser used to read still read`() {
        assertEquals(noon, FeedDates.parse("2026-12-08T12:00:00Z"))
        assertEquals(noon, FeedDates.parse("2026-12-08T12:00:00+00:00"))
        assertEquals(noon, FeedDates.parse("2026-12-08T13:00:00+01:00"))
        assertEquals(Instant.parse("2026-12-08T12:00:00.123456789Z"), FeedDates.parse("2026-12-08T12:00:00.123456789Z"))
    }

    @Test
    fun `an offset without a colon, a space for the T and a lower case z read too`() {
        assertEquals(noon, FeedDates.parse("2026-12-08T13:00:00+0100"))
        assertEquals(noon, FeedDates.parse("2026-12-08 12:00:00Z"))
        assertEquals(noon, FeedDates.parse("2026-12-08t12:00:00z"))
    }

    @Test
    fun `an RFC 822 date reads beside the machine dates`() {
        assertEquals(noon, FeedDates.parse("Tue, 08 Dec 2026 12:00:00 GMT"))
    }

    @Test
    fun `a date alone is midnight UTC and text that is not a date is null`() {
        assertEquals(Instant.parse("2026-12-08T00:00:00Z"), FeedDates.parse("2026-12-08"))
        assertNull(FeedDates.parse("yesterday"))
        assertNull(FeedDates.parse(""))
        assertNull(FeedDates.parse("2026-13-45T25:00:00Z"))
    }
}
