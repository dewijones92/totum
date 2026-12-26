package com.dewijones92.totum.ui.common

import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SurfaceReportTest {

    private val black = SurfaceReport(
        itemId = "vid",
        held = IntSize(-1, -1),
        shownAt = IntSize(1080, 607),
        mayBeSet = true,
        hasVideoTrack = true,
        elsewhere = false,
    )

    @Test
    fun `a picture with nowhere to draw is named, with both sizes`() {
        assertTrue(black.missing)
        val line = black.line(openForMs = 5_000)
        assertTrue(line, "NO surface" in line && "app holds=-1x-1" in line && "shown at=1080x607" in line)
    }

    @Test
    fun `a surface that arrived, a sound and a cast are not black`() {
        assertFalse(black.copy(held = IntSize(1080, 607)).missing)
        assertFalse(black.copy(hasVideoTrack = false).missing)
        assertFalse(black.copy(elsewhere = true).missing)
    }
}
