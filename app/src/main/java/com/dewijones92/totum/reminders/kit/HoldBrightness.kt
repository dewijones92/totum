package com.dewijones92.totum.reminders.kit

import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import com.dewijones92.totum.common.Diag

@Composable
fun HoldBrightness(level: Float?, tag: String) {
    val window = LocalActivity.current?.window
    DisposableEffect(window, level) {
        if (level != null) {
            Diag.log(tag, "dewidebug this page dims the screen to $level")
            window?.setBrightness(level)
        }
        onDispose {
            if (level != null) {
                window?.setBrightness(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE)
                Diag.log(tag, "dewidebug this page gave the screen's own brightness back")
            }
        }
    }
}

private fun Window.setBrightness(level: Float) {
    attributes = attributes.apply { screenBrightness = level }
}
