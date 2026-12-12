package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.update.AppVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PiVersionCheckTest {

    private fun problem(phone: String?, pi: String?, missed: List<String> = emptyList()) = (
        PiVersionCheck.judge(phone, pi, missed) as? PiVersionVerdict.Apart
        )?.problem

    @Test
    fun `the same release is fine`() {
        assertNull(problem("0.1.640", "0.1.640"))
    }

    @Test
    fun `up to nine releases apart is fine either way`() {
        assertNull(problem("0.1.641", "0.1.640"))
        assertNull(problem("0.1.640", "0.1.641"))
        assertNull(problem("0.1.649", "0.1.640"))
        assertNull(problem("0.1.640", "0.1.649"))
    }

    @Test
    fun `ten releases apart is a warning that starts with an emoji and names both versions`() {
        val found = problem("0.1.650", "0.1.640")!!
        assertEquals(PiVersionCheck.KEY, found.key)
        assertEquals(HomeSeverity.WARNING, found.severity)
        assertTrue(found.text, found.text.startsWith("⚠️"))
        assertTrue(found.text, "0.1.640" in found.text && "0.1.650" in found.text)
        assertTrue(found.text, "Pi is updated" in found.text)
    }

    @Test
    fun `a phone behind the Pi is told to update the phone`() {
        val found = problem("0.1.600", "0.1.640")!!
        assertTrue(found.text, "update the phone" in found.text)
        assertTrue(found.text, "40 releases apart" in found.text)
    }

    @Test
    fun `numbers compare as numbers not as text`() {
        assertNull(problem("0.1.100", "0.1.99"))
        assertTrue(problem("0.1.110", "0.1.99") != null)
    }

    @Test
    fun `a build nobody numbered says nothing and says why`() {
        assertNull(problem("0.1.0-dev", "0.1.640"))
        assertTrue(PiVersionCheck.judge("0.1.0-dev", "0.1.640").reason.contains("not a numbered release"))
        assertNull(problem("0.1.640", "dev"))
    }

    @Test
    fun `an older Pi that does not say its version says nothing and says why`() {
        assertNull(problem("0.1.640", null))
        assertTrue(PiVersionCheck.judge("0.1.640", null).reason.contains("did not say"))
        assertNull(problem(null, "0.1.640"))
    }

    @Test
    fun `different release lines are always apart`() {
        assertTrue(problem("0.2.1", "0.1.1") != null)
    }

    @Test
    fun `the reason says how far apart and the point the banner starts at`() {
        val quiet = PiVersionCheck.judge("0.1.645", "0.1.640").reason
        assertTrue(quiet, "5 release(s) apart" in quiet && "banner starts at 10" in quiet)
        val loud = PiVersionCheck.judge("0.1.650", "0.1.640").reason
        assertTrue(loud, "10 releases apart" in loud && "0.1.650" in loud && "0.1.640" in loud)
    }

    @Test
    fun `a phone call that got no such route raises the banner even when the versions are close`() {
        val found = problem("0.1.642", "0.1.641", listOf("GET /inbox"))!!
        assertEquals(PiVersionCheck.KEY, found.key)
        assertEquals(HomeSeverity.WARNING, found.severity)
        assertTrue(found.text, found.text.startsWith("⚠️"))
        assertTrue(found.text, "GET /inbox" in found.text && "0.1.641" in found.text && "0.1.642" in found.text)
        assertTrue(found.text, "needs updating" in found.text)
    }

    @Test
    fun `a missed route raises the banner when the Pi says no version at all`() {
        val found = problem("0.1.642", null, listOf("GET /inbox"))!!
        assertTrue(found.text, "GET /inbox" in found.text)
        assertTrue(found.text, "0.1.642" in found.text)
        val reason = (PiVersionCheck.judge("0.1.642", null, listOf("GET /inbox")) as PiVersionVerdict.Apart).reason
        assertTrue(reason, "GET /inbox" in reason && "did not say" in reason)
    }

    @Test
    fun `several missed routes are all named once`() {
        val found = problem("0.1.642", "0.1.641", listOf("GET /inbox", "POST /inbox/send"))!!
        assertTrue(found.text, "GET /inbox" in found.text && "POST /inbox/send" in found.text)
    }

    @Test
    fun `releasesApart is the gap in the last number on one line`() {
        assertEquals(3, AppVersion.parse("0.1.10")!!.releasesApart(AppVersion.parse("0.1.7")!!))
        assertNull(AppVersion.parse("0.2.10")!!.releasesApart(AppVersion.parse("0.1.7")!!))
    }
}
