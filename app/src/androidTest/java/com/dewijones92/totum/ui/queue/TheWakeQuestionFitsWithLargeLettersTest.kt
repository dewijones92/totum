package com.dewijones92.totum.ui.queue

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.support.PhoneInHand
import com.dewijones92.totum.ui.TestShots
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource

/** The phone's own setting is changed here, because a dialog is a window of its own and reads that. */
class TheWakeQuestionFitsWithLargeLettersTest {

    @get:Rule(order = 0)
    val largestLetters = object : ExternalResource() {
        override fun before() = PhoneInHand.letters(2f)
        override fun after() = PhoneInHand.letters(1f)
    }

    @get:Rule(order = 1)
    val compose = createComposeRule()

    @Test
    fun everyAnswerCanBeReachedAndSoCanTheWayBack() {
        val shell = SleepyTvShell(compose)
        shell.open()
        shell.pickTheTv()
        TestShots.take("wake-question-largest-letters")
        compose.onNodeWithText("Cancel").assertIsDisplayed()
        compose.onNodeWithTag(WAKE_ONLY_OPEN_TAG).performScrollTo().assertIsDisplayed()
        TestShots.take("wake-question-largest-letters-scrolled")
        compose.onNodeWithTag(WAKE_YES_TAG).performScrollTo().assertIsDisplayed().performClick()
        shell.isSent(TargetAction.WAKE)

        shell.backToThePhone()
        shell.comesUp(WOKEN_ROWS_TAG)
        TestShots.take("woken-largest-letters")
        compose.onNodeWithTag(WOKEN_LEAVE_PREFIX + SleepyTvShell.ID).assertIsDisplayed()
        compose.onNodeWithTag(WOKEN_OFF_PREFIX + SleepyTvShell.ID).assertIsDisplayed().performClick()

        shell.isSent(TargetAction.WAKE, TargetAction.SWITCH_OFF)
    }
}
