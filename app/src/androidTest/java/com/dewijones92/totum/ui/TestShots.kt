package com.dewijones92.totum.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

internal object TestShots {

    fun take(name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val arguments = InstrumentationRegistry.getArguments()
        val asked = arguments.getString(ARGUMENT) ?: return
        Thread.sleep(if (asked == WITHOUT_HEADS_UPS) SCREEN_DRAWN_MS else HEADS_UP_GONE_MS)
        val kept = arguments.getString(KEPT_BY_GRADLE)?.let(::File)
        val dir = (kept ?: File(instrumentation.targetContext.getExternalFilesDir(null), "shots")).apply { mkdirs() }
        val bitmap = instrumentation.uiAutomation.takeScreenshot()
        if (bitmap == null) {
            Log.w(TAG, "dewidebug shot $name: the device gave no picture")
            return
        }
        val file = File(dir, "$name.png")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
        Log.i(TAG, "dewidebug shot $name: ${file.length()} bytes in $dir")
    }

    private const val TAG = "TestShots"
    private const val ARGUMENT = "shots"
    private const val WITHOUT_HEADS_UPS = "no-heads-ups"
    private const val KEPT_BY_GRADLE = "additionalTestOutputDir"
    private const val PNG_QUALITY = 100
    private const val HEADS_UP_GONE_MS = 6_000L
    private const val SCREEN_DRAWN_MS = 500L
}
