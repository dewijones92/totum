package com.dewijones92.totum.ui.common

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.diagnostics.SendReportActivity
import com.dewijones92.totum.exsurge.RestartClockActivity
import com.dewijones92.totum.recorder.RecorderActivity
import com.dewijones92.totum.support.LeavesTheAppAsItFound
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class ADialogActivityHasOneWindowTest {
    @get:Rule(order = LeavesTheAppAsItFound.OUTERMOST)
    val leavesTheAppAsItFound = LeavesTheAppAsItFound()

    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val recorder = RecorderActivity.intent(context, from = "test")
    private val report = Intent(context, SendReportActivity::class.java)
    private val restartClock = RestartClockActivity.intent(context, "test")

    private fun <A : Activity> ActivityScenario<A>.hasOneWindow(title: Int, picture: String) {
        val shown = compose.onNode(isDialog()).assertIsDisplayed().fetchSemanticsNode()
        TestShots.take(picture)
        assertEquals(context.getString(title), shown.config[SemanticsProperties.PaneTitle])
        onActivity { assertSame(it.window.decorView, (shown.root as ViewRootForTest).view.rootView) }
    }

    private fun ActivityScenario<*>.isGone() =
        PhoneInHand.eventually { state == Lifecycle.State.DESTROYED }

    @Test
    fun theRecordersOptions() {
        ActivityScenario.launch<RecorderActivity>(recorder).use { screen ->
            screen.hasOneWindow(R.string.recorder_dialog_title, "one-window-recorder")
        }
    }

    @Test
    fun aReportCanTellWhetherTheOptionsHadTheFocus() {
        val before = Diag.sink
        val said = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { level, tag, message, error ->
            before.write(level, tag, message, error)
            if (tag == "dialog-page") said += message
        }
        try {
            ActivityScenario.launch<RecorderActivity>(recorder).use {
                val line = "dewidebug RecorderActivity has the focus: true"
                val told = PhoneInHand.eventually {
                    compose.waitForIdle()
                    said.lastOrNull() == line
                }
                assertTrue("the log says $said", told)
            }
        } finally {
            Diag.sink = before
        }
    }

    @Test
    fun theRestartOfTheClock() {
        ActivityScenario.launch<RestartClockActivity>(restartClock).use { screen ->
            screen.hasOneWindow(R.string.exsurge_restart_title, "one-window-restart-clock")
        }
    }

    @Test
    fun aReportAndWhatWasTypedStaysWhenThePhoneIsTurned() {
        ActivityScenario.launch<SendReportActivity>(report).use { screen ->
            screen.hasOneWindow(R.string.settings_diagnostics_note_title, "one-window-report")
            compose.onNodeWithTag(NOTE).performClick().performTextInput("the list is empty")

            screen.recreate()

            compose.onNodeWithTag(NOTE).assertTextContains("the list is empty")
            screen.hasOneWindow(R.string.settings_diagnostics_note_title, "one-window-report-after-a-turn")
        }
    }

    @Test
    fun theButtonsOfAReportAreReachedAboveTheKeyboardWithTheLargestLetters() {
        PhoneInHand.letters(2f)
        try {
            ActivityScenario.launch<SendReportActivity>(report).use {
                compose.onNodeWithTag(NOTE).performScrollTo().performClick().performTextInput("the list is empty")
                TestShots.take("one-window-report-largest-letters-keyboard")
                compose.onNodeWithTag(NOTE).assertTextContains("the list is empty")
                compose.onNodeWithText(context.getString(R.string.report_github_preview_button)).assertIsDisplayed()
                compose.onNodeWithText(context.getString(R.string.cancel)).assertIsDisplayed()
            }
        } finally {
            PhoneInHand.letters(1f)
        }
    }

    @Test
    fun aTapBesideItAndBackCloseItAndATapOnItDoesNot() {
        ActivityScenario.launch<RestartClockActivity>(restartClock).use { screen ->
            compose.onNode(isDialog()).performTouchInput { click(topCenter + Offset(0f, NEAR_THE_EDGE)) }
            compose.waitForIdle()
            assertEquals(Lifecycle.State.RESUMED, screen.state)

            compose.onNode(isRoot()).performTouchInput { click(Offset(centerX, height * BELOW_THE_BOX)) }
            assertTrue("a tap beside it does not close it", screen.isGone())
        }
        ActivityScenario.launch<RecorderActivity>(recorder).use { screen ->
            compose.onNode(isDialog()).assertIsDisplayed()
            PhoneInHand.shell("input keyevent KEYCODE_BACK")
            assertTrue("back does not close it", screen.isGone())
        }
    }

    private companion object {
        const val NOTE = "diagnostics-note"
        const val NEAR_THE_EDGE = 5f
        const val BELOW_THE_BOX = 0.85f
    }
}
