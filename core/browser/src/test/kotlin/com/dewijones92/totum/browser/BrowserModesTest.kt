package com.dewijones92.totum.browser

import com.dewijones92.totum.common.Breadcrumbs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserModesTest {
    @Test
    fun `default modes let the screen sleep and keep browser chrome visible`() {
        val modes = BrowserModes()
        assertFalse(modes.keepScreenAwake)
        assertFalse(modes.userFullScreen)
        assertFalse(modes.isFullScreen(pageFullScreen = false))
        assertTrue(modes.isFullScreen(pageFullScreen = true))
        assertFalse(modes.showsExitFullScreen(pageFullScreen = false))
        assertFalse(modes.showsExitFullScreen(pageFullScreen = true))
    }

    @Test
    fun `toggling keep screen awake changes only the awake flag`() {
        val awake = BrowserModes().withKeepScreenAwake(true)
        assertTrue(awake.keepScreenAwake)
        assertFalse(awake.userFullScreen)
        assertFalse(awake.isFullScreen(pageFullScreen = false))

        val asleep = awake.withKeepScreenAwake(false)
        assertFalse(asleep.keepScreenAwake)
        assertFalse(asleep.userFullScreen)
    }

    @Test
    fun `user fullscreen hides chrome and hides the exit pill while a page video is fullscreen`() {
        val full = BrowserModes().withUserFullScreen(true)
        assertTrue(full.userFullScreen)
        assertTrue(full.isFullScreen(pageFullScreen = false))
        assertTrue(full.showsExitFullScreen(pageFullScreen = false))
        assertTrue(full.isFullScreen(pageFullScreen = true))
        assertFalse(full.showsExitFullScreen(pageFullScreen = true))

        val normal = full.withUserFullScreen(false)
        assertFalse(normal.userFullScreen)
        assertFalse(normal.isFullScreen(pageFullScreen = false))
        assertFalse(normal.showsExitFullScreen(pageFullScreen = false))
    }

    @Test
    fun `screen awake and fullscreen toggles are logged under browser with dewidebug`() {
        val beforeAwake = BrowserLog.count(Happened.SCREEN_AWAKE_ON)
        val beforeFull = BrowserLog.count(Happened.FULL_SCREEN_ON)
        BrowserLog.happened(Happened.SCREEN_AWAKE_ON)
        BrowserLog.happened(Happened.SCREEN_AWAKE_OFF)
        BrowserLog.happened(Happened.FULL_SCREEN_ON)
        BrowserLog.happened(Happened.FULL_SCREEN_OFF)
        assertEquals(beforeAwake + 1, BrowserLog.count(Happened.SCREEN_AWAKE_ON))
        assertEquals(beforeFull + 1, BrowserLog.count(Happened.FULL_SCREEN_ON))
        val lines = Breadcrumbs.snapshot().filter { it.tag == "browser" }.map { it.message }
        assertTrue(lines.any { it == "dewidebug screen awake on [times=${beforeAwake + 1}]" })
        assertTrue(lines.any { it == "dewidebug full screen on [times=${beforeFull + 1}]" })
        assertTrue(lines.any { it.startsWith("dewidebug screen awake off ") })
        assertTrue(lines.any { it.startsWith("dewidebug full screen off ") })
    }
}
