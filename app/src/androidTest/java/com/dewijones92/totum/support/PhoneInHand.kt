package com.dewijones92.totum.support

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.ActivityManager
import android.content.Context
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry

object PhoneInHand {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val activities = context.getSystemService(ActivityManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val automation = InstrumentationRegistry.getInstrumentation().uiAutomation

    val pinned: Boolean get() = activities.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
    val screenOn: Boolean get() = power.isInteractive
    val anAlarmSounds: Boolean
        get() = audio.activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }

    fun pin(task: Int) {
        shell("am task lock $task")
        check(eventually { pinned }) { "this device did not pin task $task" }
    }

    fun leaveThePin() {
        if (pinned) shell("am task lock stop")
        eventually { !pinned }
    }

    fun bringForward(task: Int) = activities.appTasks.first { it.taskInfo?.taskId == task }.moveToFront()

    fun sleep() {
        shell("input keyevent KEYCODE_SLEEP")
        check(eventually { !screenOn }) { "the screen did not go off" }
    }

    fun wake() {
        shell("input keyevent KEYCODE_WAKEUP")
        eventually { screenOn }
        shell("wm dismiss-keyguard")
    }

    fun touch(at: Rect) = touch(at.exactCenterX(), at.exactCenterY())

    fun touch(x: Float, y: Float) {
        val down = SystemClock.uptimeMillis()
        listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP).forEach { action ->
            val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event, true)
            event.recycle()
        }
    }

    fun whereOnTheScreen(words: String): Rect? {
        automation.serviceInfo = automation.serviceInfo.apply {
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
        if (!screenOn) return null
        return automation.windows.firstNotNullOfOrNull { it.root?.find(words) }
    }

    fun describedOnTheScreen(): List<Pair<String, Rect>> =
        automation.windows.flatMap { it.root?.described().orEmpty() }

    private fun AccessibilityNodeInfo.described(): List<Pair<String, Rect>> {
        val own = contentDescription?.takeIf { isVisibleToUser }
            ?.let { it.toString() to Rect().also(::getBoundsInScreen) }
        return listOfNotNull(own) + (0 until childCount).flatMap { getChild(it)?.described().orEmpty() }
    }

    private fun AccessibilityNodeInfo.find(words: String): Rect? = when {
        !isVisibleToUser -> null
        text?.toString().equals(words, ignoreCase = true) -> Rect().also(::getBoundsInScreen)
        else -> (0 until childCount).firstNotNullOfOrNull { getChild(it)?.find(words) }
    }

    fun eventually(withinMs: Long = WITHIN_MS, isTrue: () -> Boolean): Boolean {
        val giveUpAt = System.currentTimeMillis() + withinMs
        while (System.currentTimeMillis() < giveUpAt) {
            if (isTrue()) return true
            Thread.sleep(POLL_MS)
        }
        return isTrue()
    }

    fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
            .bufferedReader().use { it.readText() }

    private const val WITHIN_MS = 10_000L
    private const val POLL_MS = 100L
}
