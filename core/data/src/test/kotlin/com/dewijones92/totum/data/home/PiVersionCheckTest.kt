package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.update.AppVersion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PiVersionCheckTest {

    private fun problem(phone: String?, pi: String?) = (
        PiVersionCheck.judge(
            phone,
            pi
        ) as? PiVersionVerdict.Apart
        )?.problem

    @Test
    fun `the same release is fine`() {
        assertNull(problem("0.1.640", "0.1.640"))
    }

    @Test
    fun `one release apart is fine either way`() {
        assertNull(problem("0.1.641", "0.1.640"))
        assertNull(problem("0.1.640", "0.1.641"))
    }

    @Test
    fun `two releases apart is a warning that starts with an emoji and names both versions`() {
        val found = problem("0.1.642", "0.1.640")!!
        assertEquals(PiVersionCheck.KEY, found.key)
        assertEquals(HomeSeverity.WARNING, found.severity)
        assertTrue(found.text, found.text.startsWith("⚠️"))
        assertTrue(found.text, "0.1.640" in found.text && "0.1.642" in found.text)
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
        assertTrue(problem("0.1.101", "0.1.99") != null)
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
    fun `releasesApart is the gap in the last number on one line`() {
        assertEquals(3, AppVersion.parse("0.1.10")!!.releasesApart(AppVersion.parse("0.1.7")!!))
        assertNull(AppVersion.parse("0.2.10")!!.releasesApart(AppVersion.parse("0.1.7")!!))
    }
}
