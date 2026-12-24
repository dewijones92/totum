package com.dewijones92.totum.ui.player

import android.content.res.Configuration.ORIENTATION_LANDSCAPE
import android.content.res.Configuration.ORIENTATION_PORTRAIT
import org.junit.Assert.assertEquals
import org.junit.Test

/** What turning the device does to fullscreen, with and without the padlock. */
class FullscreenModeTest {

    private fun FullscreenMode.after(orientation: Int, hasVideo: Boolean = true, locked: Boolean = false) =
        fullscreenModeAfter(this, orientation, hasVideo, gestureLocked = locked)

    @Test
    fun `turning to landscape opens a video fullscreen and turning back closes it`() {
        val turned = FullscreenMode.WINDOWED.after(ORIENTATION_LANDSCAPE)

        assertEquals(FullscreenMode.ROTATED, turned)
        assertEquals(FullscreenMode.WINDOWED, turned.after(ORIENTATION_PORTRAIT))
    }

    @Test
    fun `turning the device while locked does not leave fullscreen, and unlocking then does`() {
        val turned = FullscreenMode.WINDOWED.after(ORIENTATION_LANDSCAPE)
        val turnedBackLocked = turned.after(ORIENTATION_PORTRAIT, locked = true)

        assertEquals(FullscreenMode.ROTATED, turnedBackLocked)
        assertEquals(FullscreenMode.WINDOWED, turnedBackLocked.after(ORIENTATION_PORTRAIT, locked = false))
    }

    @Test
    fun `fullscreen opened by its button stays when the device turns`() {
        assertEquals(FullscreenMode.MANUAL, FullscreenMode.MANUAL.after(ORIENTATION_PORTRAIT))
    }

    @Test
    fun `audio is not opened fullscreen by turning`() {
        assertEquals(FullscreenMode.WINDOWED, FullscreenMode.WINDOWED.after(ORIENTATION_LANDSCAPE, hasVideo = false))
    }
}
