package com.dewijones92.totum.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PictureSurfaceTest {

    @Test
    fun `a surface size of zero by zero is a cleared surface, so nothing is on screen`() {
        val cleared = PictureSurface(widthPx = 0, heightPx = 0)

        assertFalse(cleared.attached)
        assertEquals("none (size 0x0: cleared, the page is not open or the app is in the background)", cleared.text)
    }

    @Test
    fun `an attached surface whose size the player was not told is still a surface`() {
        val unsized = PictureSurface(widthPx = -1, heightPx = -1)

        assertTrue(unsized.attached)
        assertEquals("attached, size not reported", unsized.text)
    }

    @Test
    fun `an attached surface with a size says it`() {
        val sized = PictureSurface(widthPx = 1080, heightPx = 608)

        assertTrue(sized.attached)
        assertEquals("attached 1080x608", sized.text)
    }
}
