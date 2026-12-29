package com.dewijones92.totum.browser.app

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import com.dewijones92.totum.browser.AdBlockerState
import com.dewijones92.totum.browser.KidLockSays
import com.dewijones92.totum.browser.TabKind
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

internal class OtherAppsAtTheDoorTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private fun knock(intent: Intent, look: () -> Unit) {
        val asked = intent.setClass(app, BrowserActivity::class.java)
        ActivityScenario.launch<BrowserActivity>(asked).use { look() }
    }

    private fun says(text: Int) = compose.waitUntil(PAGE_MS) {
        compose.onAllNodes(hasText(app.getString(text))).fetchSemanticsNodes().isNotEmpty()
    }

    @Test
    fun anotherAppDoesNotLeadIntoTheHomeOrTheTablet() {
        val ways = mapOf(
            "http://192.168.1.1/restart" to R.string.door_home,
            "file:///system/build.prop" to R.string.door_not_a_page,
            "about:config" to R.string.door_not_a_page,
        )
        ways.forEach { (address, says) ->
            knock(Intent(Intent.ACTION_VIEW, Uri.parse(address))) { says(says) }
        }
        shot("another-app-asked-for-something-that-is-no-page")
    }

    @Test
    fun everyWayInIsShutWhileTheKidLockIsOn() {
        val asks = app.asksForTheKidLock
        val address = "http://news.example/"
        try {
            app.asksForTheKidLock = { answer -> answer(KidLockSays.LOCKED) }
            listOf(
                Intent(Intent.ACTION_MAIN),
                Intent(Intent.ACTION_VIEW, Uri.parse(address)),
                Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, address),
            ).forEach { way -> knock(way) { says(R.string.door_kid_lock) } }
            shot("the-kid-lock-is-on")
            assertEquals(false, onMain { app.home.shelf.awake.any { it.lastAsked?.whole == address } })
        } finally {
            app.asksForTheKidLock = asks
        }
    }

    @Test
    fun anAnswerToAnEarlierKnockOpensNothingAndAPageIsOpenedOnce() {
        val asks = app.asksForTheKidLock
        val address = "http://news.example/late"
        val waiting = CopyOnWriteArrayList<(KidLockSays) -> Unit>()
        val tabsOfIt = { app.home.shelf.awake.count { it.lastAsked?.whole == address } }
        val asked = Intent(Intent.ACTION_VIEW, Uri.parse(address)).setClass(app, BrowserActivity::class.java)
        try {
            app.asksForTheKidLock = { answer -> waiting += answer }
            ActivityScenario.launch<BrowserActivity>(asked).use { screen ->
                until("it knocked") { waiting.size == 1 }
                screen.moveToState(Lifecycle.State.CREATED).moveToState(Lifecycle.State.RESUMED)
                until("it knocked again") { waiting.size == 2 }
                onMain { waiting[0](KidLockSays.NOT_LOCKED) }
                says(R.string.door_asking)
                onMain { waiting[1](KidLockSays.LOCKED) }
                says(R.string.door_kid_lock)
                assertEquals(0, onMain(tabsOfIt))
                screen.recreate()
                until("it knocked when it was made anew") { waiting.size == 3 }
                onMain { waiting.forEach { answer -> answer(KidLockSays.NOT_LOCKED) } }
                assertEquals(1, onMain(tabsOfIt))
                onMain { TabKind.entries.forEach(app.home.shelf::closeAll) }
            }
        } finally {
            app.asksForTheKidLock = asks
        }
    }

    @Test
    fun aSharedTextWithAPageOpensThatPage() {
        val shared = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "Look: http://news.example/shared")
        knock(shared) {
            until("the tab is there", SLOW_MS) {
                app.home.shelf.current?.lastAsked?.whole == "http://news.example/shared"
            }
            onMain { TabKind.entries.forEach(app.home.shelf::closeAll) }
        }
    }

    @Test
    fun theStartPageIsThereWhenItIsOpenedByItself() {
        knock(Intent(Intent.ACTION_MAIN)) {
            until("uBlock Origin is ready", SLOW_MS) { app.home.guard.state == AdBlockerState.READY }
            onMain { TabKind.entries.forEach(app.home.shelf::closeAll) }
            says(R.string.start_title)
            shot("the-start-page")
            compose.onNodeWithText(app.getString(R.string.start_title)).assertExists()
            compose.onNodeWithText("🗂️0").performClick()
            says(R.string.tabs_new_private)
            compose.onNodeWithText(app.getString(R.string.tabs_new_private)).performClick()
            says(R.string.start_private)
            shot("a-new-private-tab")
            assertEquals(true, onMain { app.home.shelf.hasPrivateTabs })
            onMain { app.home.shelf.closeAll(TabKind.PRIVATE) }
        }
    }
}
