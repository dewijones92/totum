package com.dewijones92.totum.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ThrottleLedgerTest {

    private var nowMs = 10_000L
    private val ledger = ThrottleLedger { nowMs }
    private val tv = "https://rr1.test/videoplayback?id=abc&expire=1900000000&c=TVHTML5&itag=140"

    @Before fun clean() = Vitals.clear()

    @Test
    fun `a report is keyed on the file, its expiry and its client, not on which itag`() {
        val video = "https://rr1.test/videoplayback?id=abc&expire=1900000000&c=TVHTML5&itag=137"

        assertEquals(ThrottleLedger.keyOf(tv), ThrottleLedger.keyOf(video))
        assertEquals("TVHTML5", ThrottleLedger.clientOf(tv))
        assertEquals("unknown", ThrottleLedger.clientOf("https://x.test/a.mp3"))
    }

    @Test
    fun `reports come back in order and only the ones not yet seen`() {
        val first = ledger.report(tv, 40_000)
        val second = ledger.report("$tv&n=2", 30_000)

        assertEquals(listOf(first, second), ledger.since(0))
        assertEquals(listOf(second), ledger.since(first.seq))
        assertEquals(emptyList<ThrottleLedger.Throttle>(), ledger.since(second.seq))
    }

    @Test
    fun `a stream is counted once per client however many of its ranges drip`() {
        ledger.report(tv, 40_000)
        ledger.report(tv, 41_000)
        ledger.report("https://rr2.test/videoplayback?id=zzz&expire=1900000001&c=WEB_EMBEDDED_PLAYER", 9_000)

        val vitals = Vitals.snapshot()
        assertEquals("2", vitals["playback.throttledStreams"])
        assertEquals("1", vitals["playback.throttledStreams.TVHTML5"])
        assertEquals("1", vitals["playback.throttledStreams.WEB_EMBEDDED_PLAYER"])
    }

    @Test
    fun `the server is blamed only while the newest report is recent`() {
        assertFalse(ledger.blamedWithin())
        ledger.report(tv, 40_000)
        nowMs += ThrottleLedger.RECENT_MS - 1
        assertTrue(ledger.blamedWithin())
        nowMs += 2
        assertFalse(ledger.blamedWithin())
    }
}
