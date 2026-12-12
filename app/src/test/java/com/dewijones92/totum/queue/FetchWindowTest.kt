package com.dewijones92.totum.queue

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FetchWindowTest {

    @Test
    fun `Wi-Fi only refuses a metered network and nothing else`() {
        assertFalse(FetchWindow.networkAllows(wifiOnly = true, metered = true))
        assertTrue(FetchWindow.networkAllows(wifiOnly = true, metered = false))
        assertTrue(FetchWindow.networkAllows(wifiOnly = false, metered = true))
        assertTrue(FetchWindow.networkAllows(wifiOnly = false, metered = false))
    }

    @Test
    fun `the window is open only when automatic downloads are on and the network allows`() {
        assertTrue(FetchWindow(enabled = true, wifiOnly = true, metered = false).open)
        assertFalse(FetchWindow(enabled = false, wifiOnly = true, metered = false).open)
        assertFalse(FetchWindow(enabled = true, wifiOnly = true, metered = true).open)
    }

    @Test
    fun `it says why it opened and why it closed`() {
        val closed = FetchWindow(enabled = true, wifiOnly = true, metered = true)

        assertEquals(
            "the phone joined an unmetered network",
            closed.copy(metered = false).whyOpenedAfter(closed),
        )
        assertEquals("Wi-Fi only was switched off", closed.copy(wifiOnly = false).whyOpenedAfter(closed))
        assertEquals(
            "automatic downloads were switched on",
            closed.copy(enabled = true).whyOpenedAfter(closed.copy(enabled = false)),
        )
        assertEquals(
            "the phone moved onto a metered network",
            closed.whyClosedAfter(closed.copy(metered = false)),
        )
    }

    @Test
    fun `a window is built from the settings and the network and repeats are dropped`() = runTest {
        val seen = FetchWindow.changes(
            settings = flowOf(true to true, true to true, true to true),
            metered = flowOf(true),
        ).toList()

        assertEquals(listOf(FetchWindow(enabled = true, wifiOnly = true, metered = true)), seen)
    }
}
