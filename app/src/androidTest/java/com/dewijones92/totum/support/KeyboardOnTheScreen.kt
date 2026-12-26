package com.dewijones92.totum.support

import android.view.Choreographer
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.junit.rules.ExternalResource
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * The keyboard is on the screen when a text field asks for it, also on a device that has keys of its own.
 *
 * It comes a few hundred ms after it was asked for, and Compose does not know that it is on its way: `waitForIdle` is
 * over before it. Hiding it in that time does not call it off. It then comes up and goes again, all that stands above
 * it moves, and a tap in that moment misses. So [close] waits for it to come before it closes it.
 */
class KeyboardOnTheScreen : ExternalResource() {
    private lateinit var found: String

    override fun before() {
        found = PhoneInHand.shell("settings get secure $SETTING").trim()
        PhoneInHand.shell("settings put secure $SETTING 1")
    }

    override fun after() {
        PhoneInHand.shell("settings put secure $SETTING ${found.takeIf { it == "1" } ?: "0"}")
    }

    /** Where its top is in the window of [root], or null while it is not up. */
    fun topIn(root: View): Int? {
        val insets = ViewCompat.getRootWindowInsets(root)?.takeIf { it.isVisible(IME) } ?: return null
        return root.height - insets.getInsets(IME).bottom
    }

    /** Closes the keyboard that a text field has asked for, as Back does, once it is there. */
    fun close(compose: ComposeTestRule) {
        compose.waitUntil("the keyboard to come up", WAIT_MS) { compose.isItUp() }
        compose.runOnUiThread {
            WindowInspector.getGlobalWindowViews().forEach { root ->
                root.findFocus()?.let { focused ->
                    root.context.getSystemService(InputMethodManager::class.java)
                        ?.hideSoftInputFromWindow(focused.windowToken, 0)
                    focused.clearFocus()
                }
                root.windowInsetsController?.hide(WindowInsets.Type.ime())
            }
        }
        compose.waitUntil("the keyboard to be gone", WAIT_MS) { !compose.isItUp() }
    }

    /** Waits until [node] has kept its place for [STILL_FOR_FRAMES] frames with no keyboard, so a tap lands on it. */
    fun waitUntilStill(compose: ComposeTestRule, node: SemanticsNodeInteraction) {
        var was: Rect? = null
        var stillFor = 0
        compose.waitUntil("what is to be tapped to stand still", WAIT_MS) {
            compose.nextFrame()
            val now = node.fetchSemanticsNode().boundsInWindow
            stillFor = if (now == was && !compose.isItUp()) stillFor + 1 else 0
            was = now
            stillFor >= STILL_FOR_FRAMES
        }
    }

    private fun ComposeTestRule.isItUp(): Boolean =
        runOnUiThread { WindowInspector.getGlobalWindowViews().any { topIn(it) != null } }

    private fun ComposeTestRule.nextFrame() {
        val drawn = CountDownLatch(1)
        runOnUiThread { Choreographer.getInstance().postFrameCallback { drawn.countDown() } }
        check(drawn.await(WAIT_MS, TimeUnit.MILLISECONDS)) { "no frame in ${WAIT_MS}ms" }
    }

    companion object {
        /** Around the rule that opens the page, and inside [LeavesTheAppAsItFound.OUTERMOST]. */
        const val BEFORE_THE_PAGE = LeavesTheAppAsItFound.OUTERMOST + 1

        private const val SETTING = "show_ime_with_hard_keyboard"
        private const val WAIT_MS = 5_000L
        private const val STILL_FOR_FRAMES = 10
        private val IME = WindowInsetsCompat.Type.ime()
    }
}
