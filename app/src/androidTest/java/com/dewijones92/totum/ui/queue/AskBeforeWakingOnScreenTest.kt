package com.dewijones92.totum.ui.queue

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test

class AskBeforeWakingOnScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val shell by lazy { SleepyTvShell(compose) }

    @Test
    fun aSleepingTvPickedByASlipIsAskedAboutAndCancelGoesBackToThePhone() {
        shell.open()
        shell.pickTheTv()
        compose.onNodeWithText("😴 The living room TV is asleep. Wake it up?").assertIsDisplayed()
        compose.onNodeWithText("📍 You do not seem to be at home.").assertIsDisplayed()
        TestShots.take("wake-question")

        compose.onNodeWithText("Cancel").performClick()

        shell.goesAway(WAKE_QUESTION_TAG)
        compose.waitForIdle()
        assertNull(shell.chosen)
        assertEquals(emptyList<TargetAction>(), shell.sent)
    }

    @Test
    fun onlyItsQueueOpensItAndWakesNothing() {
        shell.open()
        shell.pickTheTv()

        compose.onNodeWithTag(WAKE_ONLY_OPEN_TAG).performClick()

        shell.goesAway(WAKE_QUESTION_TAG)
        compose.waitForIdle()
        assertEquals(SleepyTvShell.ID, shell.chosen)
        assertEquals(emptyList<TargetAction>(), shell.sent)
    }

    @Test
    fun wokenAndLeftAgainItCanBeSwitchedOffFromAnyTabWhileAnotherDeviceIsChosen() {
        shell.open()
        shell.pickTheTv()
        compose.onNodeWithTag(WAKE_YES_TAG).performClick()
        shell.isSent(TargetAction.WAKE)
        compose.onNodeWithTag(WOKEN_ROWS_TAG).assertDoesNotExist()

        shell.backToThePhone()
        shell.comesUp(WOKEN_ROWS_TAG)
        compose.onNodeWithText("⏰ The living room TV is waking up.").assertIsDisplayed()
        TestShots.take("woken-coming-on")

        shell.comesOn()
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodesWithText("💡 The living room TV is awake.")
                .fetchSemanticsNodes().isNotEmpty()
        }
        TestShots.take("woken-awake")
        compose.onNodeWithTag(WOKEN_OFF_PREFIX + SleepyTvShell.ID).performClick()

        shell.isSent(TargetAction.WAKE, TargetAction.SWITCH_OFF)
        shell.goesAway(WOKEN_ROWS_TAG)
    }

    @Test
    fun aTvThatIsOnCanBeSwitchedOffFromTheListOfDevicesAndWhatPlaysThereIsAskedAboutFirst() {
        shell.open { it.copy(power = TargetPower.ON, playing = true) }
        shell.openTheList()
        TestShots.take("switch-off-in-the-list")
        compose.onNodeWithTag(SWITCH_OFF_PREFIX + SleepyTvShell.ID).performClick()

        shell.comesUp(OFF_QUESTION_TAG)
        compose.onNodeWithText("▶️ It is playing: How bridges stand").assertIsDisplayed()
        TestShots.take("switch-off-question")
        assertEquals(emptyList<TargetAction>(), shell.sent)
        compose.onNodeWithTag(OFF_YES_TAG).performClick()

        shell.isSent(TargetAction.SWITCH_OFF)
        assertNull("the device chosen before is still the chosen one", shell.chosen)
    }

    private companion object {
        const val WAIT_MS = 15_000L
    }
}
