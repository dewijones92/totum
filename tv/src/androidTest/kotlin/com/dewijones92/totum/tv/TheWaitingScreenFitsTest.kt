package com.dewijones92.totum.tv

import android.graphics.Rect
import androidx.activity.compose.setContent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.eventually
import com.dewijones92.totum.theme.TotumTheme
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheWaitingScreenFitsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun whereIs(words: String): Rect? = instrumentation.uiAutomation.rootInActiveWindow
        ?.findAccessibilityNodeInfosByText(words)?.firstOrNull { it.isVisibleToUser }
        ?.let { node -> Rect().also(node::getBoundsInScreen) }

    private fun ActivityScenario<TvActivity>.shows(name: String, face: TvFace.Waiting, network: TvNetwork) {
        onActivity { activity ->
            val ready = (activity.application as TvApp).home.ready
            activity.setContent {
                TotumTheme(darkTheme = true) { TvScreen(face, null, network, 0L, 0L, ready, {}, {}) }
            }
        }
        shot(name)
        val screen = instrumentation.targetContext.resources.displayMetrics.heightPixels
        listOf("Ready for your phone", "Always ready", "Forget the 2 phones").forEach { words ->
            eventually("\"$words\" is on the screen of $name") { whereIs(words) != null }
            val at = whereIs(words)!!
            assertTrue("\"$words\" at $at fits in $screen on $name", at.top > 0 && at.bottom < screen)
        }
    }

    @Test
    fun everythingAtOnceFitsInTheLargestLetters() = withTheLargestLetters {
        ActivityScenario.launch(TvActivity::class.java).use { tv ->
            tv.shows("tv-waiting-everything", TvFace.Waiting(LONG, 2, LONG_PHONE), TvNetwork.THERE)
            tv.shows("tv-waiting-everything-chinese", TvFace.Waiting(CHINESE, 2, CHINESE), TvNetwork.THERE)
            tv.shows("tv-waiting-steps-long-name", TvFace.Waiting(LONG, 2), TvNetwork.THERE)
            tv.shows("tv-waiting-not-heard", TvFace.Waiting(LONG, 2), TvNetwork.NOT_HEARD)
        }
    }

    private companion object {
        const val LONG = "The big television in the living room upstairs, beside the window"
        const val LONG_PHONE = "The telephone with the longest name of all"
        const val CHINESE = "樓上客廳窗戶旁邊那台最大的電視機樓上客廳窗戶旁邊那台最大的電視機"
    }
}
