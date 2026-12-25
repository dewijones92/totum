package com.dewijones92.totum.ui

import android.graphics.Bitmap
import android.graphics.Color
import android.widget.Toast
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.support.ToastsOnScreen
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

    @Test
    fun aToastThatIsUpIsSeenAndWaitedFor() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.runOnMainSync {
            Toast.makeText(instrumentation.targetContext, "🍞 A toast of a test", Toast.LENGTH_SHORT).show()
        }
        assertTrue("the toast is up", ToastsOnScreen.any())

        ToastsOnScreen.waitUntilGone()

        assertFalse("the toast is gone", ToastsOnScreen.any())
    }
}
