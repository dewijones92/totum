package com.dewijones92.totum.recorder

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.MainActivity
import com.dewijones92.totum.support.ActivityWatch
import com.dewijones92.totum.support.PhoneInHand
import org.junit.Test
import java.io.File

class RaceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val out = File(context.getExternalFilesDir(null), "race").apply { mkdirs() }
    private val session = InstrumentationRegistry.getArguments().getString("session").orEmpty()
    private val ways: Map<String, Class<out Activity>> =
        mapOf("dialog" to OldRecorderActivity::class.java, "own" to RecorderActivity::class.java)
    private val watches = ways.mapValues { ActivityWatch(it.value) }

    private fun open(what: Class<out Activity>) = context.startActivity(
        Intent(context, what).setAction(RecorderActivity.ACTION_RECORD).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )

    private fun picture(name: String) {
        val shot = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        File(out, "$name.png").outputStream().use { shot.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    private fun one(way: String, n: Int) {
        val watch = watches.getValue(way)
        val before = watch.destroyed
        if (n % 3 == 0) {
            context.startActivity(MainActivity.intent(context, openPlayer = false))
            Thread.sleep(500)
        } else if (n % 3 == 1) {
            PhoneInHand.shell("input keyevent KEYCODE_HOME")
        }
        open(ways.getValue(way))
        val shown = PhoneInHand.eventually(20_000) { watch.inFront }
        Thread.sleep(500)
        if (n == 0) picture("look-$way-$session")
        PhoneInHand.shell("input keyevent KEYCODE_BACK")
        val gone = PhoneInHand.eventually(5_000) { watch.destroyed > before || !watch.inFront }
        val name = "$way-$session-$n"
        File(out, "lines.txt").appendText("$name ${if (shown && gone) "fine" else "LOST shown=$shown"}\n")
        if (shown && gone) return
        File(out, "$name-input.txt").writeText(PhoneInHand.shell("dumpsys input"))
        File(out, "$name-log.txt").writeText(PhoneInHand.shell("logcat -d -b main,system,events -t 1500"))
        picture(name)
        context.getSystemService(ActivityManager::class.java).appTasks.forEach { it.finishAndRemoveTask() }
        PhoneInHand.eventually { !watch.inFront }
    }

    @Test
    fun race() {
        watches.values.forEach((context as Application)::registerActivityLifecycleCallbacks)
        PhoneInHand.wake()
        val until = System.currentTimeMillis() + SESSION_MS
        var n = 0
        while (System.currentTimeMillis() < until) {
            ways.keys.forEach { one(it, n) }
            n++
        }
    }

    private companion object {
        const val SESSION_MS = 300_000L
    }
}
