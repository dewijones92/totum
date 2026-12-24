package com.dewijones92.totum.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class APictureWaitsForTheScreenTest {
    private val screen = Bitmap.createBitmap(320, 640, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLACK) }

    @Test
    fun aBlackScreenWithOnlyTheSystemsBarsIsNotDrawnYet() {
        screen.setPixel(20, 12, Color.WHITE)
        screen.setPixel(160, 628, Color.WHITE)

        assertTrue(TestShots.nothingIsDrawnOn(screen))
    }

    @Test
    fun oneLineOfAPageIsEnough() {
        screen.setPixel(20, 80, Color.WHITE)

        assertFalse(TestShots.nothingIsDrawnOn(screen))
    }
}
