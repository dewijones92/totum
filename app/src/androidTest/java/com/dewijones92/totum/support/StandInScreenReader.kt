package com.dewijones92.totum.support

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.UiAutomation
import android.content.Context
import android.os.ParcelFileDescriptor
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityManager
import androidx.test.platform.app.InstrumentationRegistry

/** It says nothing. That it is on is what makes Compose send what a real one would read out. */
class StandInScreenReader : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    companion object {
        private const val SETTING = "enabled_accessibility_services"
        private const val WITHIN_MS = 10_000L
        private const val LOOK_AGAIN_MS = 50L

        /** Runs [what] with it on, and leaves the phone's own accessibility services as they were. */
        fun whileOn(what: (UiAutomation) -> Unit) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            // By default a test's automation turns every accessibility service off.
            val automation = instrumentation.getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES)
            val found = automation.shell("settings get secure $SETTING").trim()
            val service = "${instrumentation.context.packageName}/${StandInScreenReader::class.java.name}"
            try {
                automation.shell("settings put secure $SETTING $service")
                waitUntilOn(instrumentation.targetContext)
                what(automation)
            } finally {
                automation.shell(
                    if (found.isEmpty() || found == "null") {
                        "settings delete secure $SETTING"
                    } else {
                        "settings put secure $SETTING $found"
                    },
                )
                instrumentation.getUiAutomation(0)
            }
        }

        private fun waitUntilOn(context: Context) {
            val manager = context.getSystemService(AccessibilityManager::class.java)
            val giveUpAt = System.currentTimeMillis() + WITHIN_MS
            while (manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK).isEmpty()) {
                check(System.currentTimeMillis() < giveUpAt) { "it was not on in ${WITHIN_MS}ms" }
                Thread.sleep(LOOK_AGAIN_MS)
            }
        }

        private fun UiAutomation.shell(command: String): String =
            ParcelFileDescriptor.AutoCloseInputStream(executeShellCommand(command))
                .bufferedReader().use { it.readText() }
    }
}
