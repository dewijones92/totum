package com.dewijones92.totum.tv

import android.graphics.Rect
import androidx.activity.compose.setContent
import androidx.compose.runtime.Composable
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.playback.cast.tv.TvFace
import com.dewijones92.totum.playback.cast.tv.TvFailure
import com.dewijones92.totum.playback.cast.tv.TvPlayerNow
import com.dewijones92.totum.playback.cast.tv.eventually
import com.dewijones92.totum.theme.TotumTheme
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheScreensFitTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun whereIs(words: String): Rect? = instrumentation.uiAutomation.rootInActiveWindow
        ?.findAccessibilityNodeInfosByText(words)?.firstOrNull { it.isVisibleToUser }
        ?.let { node -> Rect().also(node::getBoundsInScreen) }

    private fun ActivityScenario<TvActivity>.shows(
        name: String,
        words: List<String>,
        content: @Composable (TvReady) -> Unit,
    ) {
        onActivity { activity ->
            val ready = (activity.application as TvApp).home.ready
            activity.setContent { TotumTheme(darkTheme = true) { content(ready) } }
        }
        shot(name)
        val screen = instrumentation.targetContext.resources.displayMetrics.heightPixels
        words.forEach {
            eventually("\"$it\" is on the screen of $name") { whereIs(it) != null }
            val at = whereIs(it)!!
            assertTrue("\"$it\" at $at fits in $screen on $name", at.top > 0 && at.bottom < screen)
        }
    }

    private fun ActivityScenario<TvActivity>.waits(name: String, face: TvFace.Waiting, network: TvNetwork) =
        shows(name, WAITING) { TvScreen(face, null, network, 0L, 0L, it, {}, {}) }

    private fun ActivityScenario<TvActivity>.fails(name: String, why: TvFailure, words: String) =
        shows(name, listOf(words, "From $LONG_PHONE")) {
            val face = TvFace.Playing(LONG_PHONE, "A film made for this test", "Totum", TvPlayerNow(failure = why))
            TvScreen(face, null, TvNetwork.THERE, 0L, 0L, it, {}, {})
        }

    private fun everyScreen(size: String) = ActivityScenario.launch(TvActivity::class.java).use { tv ->
        tv.waits("tv-waiting-always-ready$size", TvFace.Waiting("Living room", 2), TvNetwork.THERE)
        tv.waits("tv-waiting-everything$size", TvFace.Waiting(LONG, 2, LONG_PHONE), TvNetwork.THERE)
        tv.waits("tv-waiting-everything-chinese$size", TvFace.Waiting(CHINESE, 2, CHINESE), TvNetwork.THERE)
        tv.waits("tv-waiting-long-name$size", TvFace.Waiting(LONG, 2), TvNetwork.THERE)
        tv.waits("tv-waiting-not-heard$size", TvFace.Waiting(LONG, 2), TvNetwork.NOT_HEARD)
        tv.shows("tv-ask$size", listOf("May Totum TV open by itself", "Open that page", "Not now")) {
            Ask(TvAsk.OPEN_THE_PAGE, it)
        }
        tv.shows("tv-ask-no-page$size", listOf("does not let apps open by themselves", "All right")) {
            Ask(TvAsk.THERE_IS_NO_PAGE, it)
        }
        val picture = TvFailure(TvFailure.Kind.PICTURE, "HEVC 10-bit 2160p")
        tv.fails("tv-cannot-show$size", picture, "It has no decoder for HEVC 10-bit 2160p")
        tv.fails("tv-cannot-reach$size", TvFailure(TvFailure.Kind.NOT_REACHED), "The phone did not answer")
    }

    @Test
    fun inOrdinaryLetters() = everyScreen("")

    @Test
    fun inTheLargestLetters() = withTheLargestLetters { everyScreen("-largest-letters") }

    private companion object {
        val WAITING = listOf("Ready for your phone", "Always ready", "Forget the 2 phones")
        const val LONG = "The big television in the living room upstairs, beside the window"
        const val LONG_PHONE = "The telephone with the longest name of all"
        const val CHINESE = "樓上客廳窗戶旁邊那台最大的電視機樓上客廳窗戶旁邊那台最大的電視機"
    }
}
