package com.dewijones92.totum

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreensShownTest {

    private val screens = ScreensShown()

    @Test
    fun `a screen is shown from the first one started until the last one stopped`() {
        assertFalse("a process woken in the background shows nothing", screens.shown.value)

        screens.count(1)
        screens.count(1)
        screens.count(-1)
        assertTrue("one screen handed over to another", screens.shown.value)

        screens.count(-1)
        assertFalse(screens.shown.value)
    }

    @Test
    fun `a stop without a start does not hide the next screen`() {
        screens.count(-1)
        screens.count(1)

        assertTrue(screens.shown.value)
    }
}
