package com.dewijones92.totum.browser.app

import android.view.WindowManager
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.browser.BrowserLog
import com.dewijones92.totum.browser.Happened
import mockwebserver3.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

internal class ScreenControlsTest : BrowserTest(withUBlock = true) {
    @get:Rule
    val compose = createEmptyComposeRule()

    override fun answer(path: String): MockResponse = FakeWeb.page("quiet", "<h1>Made-up news</h1>")

    @Test
    fun keepScreenAwakeToggleUpdatesWindowFlagAndMenu() {
        val activity = currentActivity()
        until("keep screen awake starts off") { !browser.modes.keepScreenAwake && !isWindowKeptAwake(activity) }

        val onBefore = BrowserLog.count(Happened.SCREEN_AWAKE_ON)
        press(hasTestTag(KEEP_SCREEN_AWAKE_TAG))
        until("keep screen awake turns on") { browser.modes.keepScreenAwake && isWindowKeptAwake(activity) }
        assertEquals(onBefore + 1, BrowserLog.count(Happened.SCREEN_AWAKE_ON))
        shot("browser-screen-awake")

        val offBefore = BrowserLog.count(Happened.SCREEN_AWAKE_OFF)
        press(hasTestTag(MENU_BUTTON_TAG))
        press(hasText(app.getString(R.string.menu_screen_awake_on)))
        until("keep screen awake turns off") { !browser.modes.keepScreenAwake && !isWindowKeptAwake(activity) }
        assertEquals(offBefore + 1, BrowserLog.count(Happened.SCREEN_AWAKE_OFF))
    }

    @Test
    fun fullScreenToggleHidesChromeAndExitsViaPillAndBack() {
        val activity = currentActivity()
        open(news.at("/quiet"))
        titleIs("quiet")

        val onBefore = BrowserLog.count(Happened.FULL_SCREEN_ON)
        press(hasTestTag(FULL_SCREEN_TAG))
        until("user fullscreen turns on") { browser.modes.userFullScreen }
        compose.waitUntil(PAGE_MS) {
            compose.onAllNodes(hasTestTag(EXIT_FULL_SCREEN_TAG)).fetchSemanticsNodes().size == 1
        }
        compose.onAllNodes(hasTestTag(FULL_SCREEN_TAG)).assertCountEquals(0)
        assertEquals(onBefore + 1, BrowserLog.count(Happened.FULL_SCREEN_ON))
        shot("browser-full-screen")

        val offBefore = BrowserLog.count(Happened.FULL_SCREEN_OFF)
        press(hasTestTag(EXIT_FULL_SCREEN_TAG))
        until("user fullscreen turns off via pill") { !browser.modes.userFullScreen }
        compose.waitUntil(PAGE_MS) {
            compose.onAllNodes(hasTestTag(FULL_SCREEN_TAG)).fetchSemanticsNodes().size == 1
        }
        assertEquals(offBefore + 1, BrowserLog.count(Happened.FULL_SCREEN_OFF))

        press(hasTestTag(MENU_BUTTON_TAG))
        press(hasText(app.getString(R.string.menu_full_screen)))
        until("user fullscreen turns on from menu") { browser.modes.userFullScreen }
        onMain { activity.onBackPressedDispatcher.onBackPressed() }
        until("back exits user fullscreen") { !browser.modes.userFullScreen }
        compose.waitUntil(PAGE_MS) {
            compose.onAllNodes(hasTestTag(FULL_SCREEN_TAG)).fetchSemanticsNodes().size == 1
        }
    }

    private fun currentActivity(): BrowserActivity {
        lateinit var found: BrowserActivity
        screen.onActivity { found = it }
        return found
    }

    private fun isWindowKeptAwake(activity: BrowserActivity): Boolean =
        activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON != 0 &&
            activity.window.decorView.keepScreenOn

    private fun press(what: SemanticsMatcher) {
        compose.waitUntil(PAGE_MS) { compose.onAllNodes(what).fetchSemanticsNodes().size == 1 }
        compose.onNode(what).performClick()
    }
}
