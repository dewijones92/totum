package com.dewijones92.totum.ui

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.support.ToastsOnScreen
import java.io.File

internal object TestShots {

    /** [withoutToasts] waits for the toasts of earlier tests to go, where one would lie over what the picture shows. */
    fun take(name: String, withoutToasts: Boolean = false) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        val asked = arguments.getString(ARGUMENT) ?: return
        if (withoutToasts) ToastsOnScreen.waitUntilGone()
        Thread.sleep(if (asked == WITHOUT_HEADS_UPS) SCREEN_DRAWN_MS else HEADS_UP_GONE_MS)
        val bitmap = onceDrawn(name) { instrumentation.uiAutomation.takeScreenshot() }
        if (bitmap == null) {
            Log.w(TAG, "dewidebug shot $name: the device gave no picture")
            return
        }
        save(name, bitmap)
    }

    /** For a picture of something bigger than the screen, which the test draws itself. */
    fun keep(name: String, draw: () -> Bitmap) {
        if (InstrumentationRegistry.getArguments().getString(ARGUMENT) != null) save(name, draw())
    }

    private fun save(name: String, bitmap: Bitmap) {
        val kept = InstrumentationRegistry.getArguments().getString(KEPT_BY_GRADLE)?.let(::File)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = (kept ?: File(context.getExternalFilesDir(null), "shots")).apply { mkdirs() }
        val file = File(dir, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        Log.i(TAG, "dewidebug shot $name: ${file.length()} bytes in $dir")
    }

    private fun onceDrawn(name: String, look: () -> Bitmap?): Bitmap? {
        val giveUpAt = SystemClock.uptimeMillis() + DRAWN_WITHIN_MS
        var bitmap = look()
        while (bitmap != null && nothingIsDrawnOn(bitmap) && SystemClock.uptimeMillis() < giveUpAt) {
            Log.i(TAG, "dewidebug shot $name: the screen is still one colour; looking again in $LOOK_AGAIN_MS ms")
            Thread.sleep(LOOK_AGAIN_MS)
            bitmap = look()
        }
        return bitmap
    }

    fun nothingIsDrawnOn(screen: Bitmap): Boolean {
        val bars = screen.height / BARS_SHARE
        val pixels = IntArray(screen.width * (screen.height - 2 * bars))
        screen.getPixels(pixels, 0, screen.width, 0, bars, screen.width, screen.height - 2 * bars)
        return pixels.all { it == pixels.first() }
    }

    private const val TAG = "TestShots"
    private const val ARGUMENT = "shots"
    private const val WITHOUT_HEADS_UPS = "no-heads-ups"
    private const val KEPT_BY_GRADLE = "additionalTestOutputDir"
    private const val PNG_QUALITY = 100
    private const val HEADS_UP_GONE_MS = 6_000L
    private const val SCREEN_DRAWN_MS = 500L
    private const val DRAWN_WITHIN_MS = 5_000L
    private const val LOOK_AGAIN_MS = 250L
    private const val BARS_SHARE = 10
}
