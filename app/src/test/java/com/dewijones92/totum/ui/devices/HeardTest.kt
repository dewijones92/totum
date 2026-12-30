package com.dewijones92.totum.ui.devices

import com.dewijones92.totum.data.home.DeviceFacts
import com.dewijones92.totum.data.home.KnownDevice
import com.dewijones92.totum.data.home.SignedInDevice
import com.dewijones92.totum.data.update.AppVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HeardTest {

    private val minute = 60_000L
    private val now = 10_000 * minute

    @Test
    fun `a dot says now, today or long ago`() {
        val cases = mapOf(
            0L to Heard.NOW,
            19 * minute to Heard.NOW,
            20 * minute to Heard.TODAY,
            24 * 60 * minute - 1 to Heard.TODAY,
            24 * 60 * minute to Heard.LONG_AGO,
        )

        cases.forEach { (ago, heard) -> assertEquals("$ago ms ago", heard, Heard.of(now - ago, now)) }
        assertEquals(Heard.LONG_AGO, Heard.of(null, now))
    }

    @Test
    fun `the later of the sign-in service and the device itself counts`() {
        val device = SignedInDevice("a1", "x", lastUsedMs = 5)
        fun told(atMs: Long) = KnownDevice("a1", facts = DeviceFacts(), toldAtMs = atMs)

        assertEquals(9L, lastHeardMs(device, told(9)))
        assertEquals(5L, lastHeardMs(device, told(2)))
        assertEquals(5L, lastHeardMs(device, null))
        assertNull(lastHeardMs(SignedInDevice("a1", "x"), null))
    }

    @Test
    fun `out of date is judged by the newest release or the newest device, whichever is newer`() {
        fun runs(totum: String) = KnownDevice("x", facts = DeviceFacts(totum = totum), toldAtMs = 1)

        assertEquals("0.1.9", newerThan("0.1.8", AppVersion.parse("0.1.9"), emptyList()).toString())
        assertEquals("0.1.10", newerThan("0.1.8", AppVersion.parse("0.1.9"), listOf(runs("0.1.10"))).toString())
        assertNull(newerThan("0.1.10", AppVersion.parse("0.1.9"), listOf(runs("0.1.10"), runs("?"))))
        assertNull("no news, no verdict", newerThan("0.1.8", null, emptyList()))
        assertNull("a build of one's own", newerThan("0.1.0-dev", AppVersion.parse("0.1.9"), emptyList()))
    }

    @Test
    fun `a country is shown by its flag`() {
        assertEquals("🇬🇧", flagOf("gb"))
        listOf("", "G", "GBR", "4G").forEach { assertEquals(it, "🏳️", flagOf(it)) }
    }
}
