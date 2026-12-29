package com.dewijones92.totum.support

import android.os.SystemClock
import android.util.Log

/**
 * The toasts Android is showing or has still to show, of every app. They are not in the page under test, they lie over
 * it, and one test's toasts are still being shown, one after the other, while the next test runs. Android's preview of
 * what was copied last lies there too, for longer than the toast that says so.
 */
object ToastsOnScreen {

    /** Android's own dump names its toast queue only while something is in it. */
    fun any(): Boolean = "Toast Queue:" in DeviceRadios.read("dumpsys notification") || previewOfACopy()

    private fun previewOfACopy(): Boolean = "ClipboardOverlay" in DeviceRadios.read("dumpsys window windows")

    /** Waits until the last one is gone. Says so in the log, and goes on, if they never end. */
    fun waitUntilGone() {
        val giveUpAt = SystemClock.uptimeMillis() + GONE_WITHIN_MS
        while (any()) {
            if (SystemClock.uptimeMillis() > giveUpAt) {
                Log.w("dewidebug", "ToastsOnScreen: still one there after ${GONE_WITHIN_MS}ms")
                return
            }
            Thread.sleep(LOOK_AGAIN_MS)
        }
    }

    // Android holds at most five for one app, and shows a long one for about 3.5 s.
    private const val GONE_WITHIN_MS = 30_000L
    private const val LOOK_AGAIN_MS = 250L
}
