package com.dewijones92.totum.tv

import android.app.Activity
import android.graphics.Bitmap
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.dewijones92.totum.playback.cast.tv.eventually
import java.io.File
import java.io.FileInputStream

internal const val SLOW_MS = 60_000L
internal const val DRAWN_MS = 1_500L

internal fun shot(name: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    Thread.sleep(DRAWN_MS)
    val picture = instrumentation.uiAutomation.takeScreenshot() ?: return
    val folder = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")?.let(::File)
        ?: File(instrumentation.targetContext.getExternalFilesDir(null), "shots")
    folder.mkdirs()
    File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, FULL_QUALITY, it) }
}

internal fun AccessibilityNodeInfo.all(): List<AccessibilityNodeInfo> =
    listOf(this) + (0 until childCount).mapNotNull { getChild(it) }.flatMap { it.all() }

internal fun everything(): List<AccessibilityNodeInfo> =
    InstrumentationRegistry.getInstrumentation().uiAutomation.rootInActiveWindow?.all().orEmpty()

internal fun chosen(): List<String> = everything()
    .filter { it.isFocused && it.isClickable }
    .map { button -> button.all().mapNotNull { it.text }.joinToString(" ") }

internal fun isChosen(button: String): Boolean = chosen().singleOrNull()?.contains(button) == true

internal fun <T> onMain(ask: () -> T): T {
    var answer: Result<T>? = null
    InstrumentationRegistry.getInstrumentation().runOnMainSync { answer = runCatching(ask) }
    return answer!!.getOrThrow()
}

internal fun withTheLargestLetters(look: () -> Unit) {
    try {
        letters(LARGEST)
        look()
    } finally {
        letters(ORDINARY)
    }
}

private fun letters(scale: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    fun isSo() = onMain { instrumentation.targetContext.resources.configuration.fontScale } == scale.toFloat()
    if (isSo()) return
    val before = screens()
    instrumentation.uiAutomation.executeShellCommand("settings put system font_scale $scale").use { answer ->
        FileInputStream(answer.fileDescriptor).use { it.readBytes() }
    }
    eventually("Android has the size, and has made the screen anew with it", SLOW_MS) {
        val now = screens()
        isSo() && now.none { it in before } && now.isEmpty() == before.isEmpty()
    }
}

private fun screens(): List<Activity> = onMain {
    ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).toList()
}

private const val LARGEST = "1.3"
private const val ORDINARY = "1.0"
private const val FULL_QUALITY = 100
