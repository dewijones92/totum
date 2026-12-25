package com.dewijones92.totum.dailyalarms

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime

class TheMorningQuestionKnowsTheTimeTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val monday = LocalDate.of(2026, 10, 5)
    private var now by mutableStateOf(monday.atTime(17, 20))
    private val answers = mutableListOf<LocalTime>()

    private fun question() = composeTestRule.setContent {
        TotumTheme(darkTheme = false) {
            QuestionScreen(DailyAlarm("pickup"), now, onAnswer = { answers += it }, onDecline = {})
        }
    }

    @Test
    fun aTimeThatHasGoneCannotBeChosenAndTheNextOneCan() {
        question()

        composeTestRule.onNodeWithTag("dailyalarm-time-17:15").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("dailyalarm-time-17:45").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("dailyalarm-yes").performScrollTo().assertIsEnabled().performClick()

        assertEquals(listOf(LocalTime.of(17, 45)), answers)
    }

    @Test
    fun aChosenTimeThatGoesWhileTheScreenIsOpenSaysSo() {
        question()
        composeTestRule.onNodeWithTag("dailyalarm-yes").performScrollTo().assertIsEnabled()

        composeTestRule.runOnIdle { now = monday.atTime(17, 31) }

        composeTestRule.onNodeWithTag("dailyalarm-yes").performScrollTo().assertIsNotEnabled()
        composeTestRule.onNodeWithTag("dailyalarm-gone").performScrollTo().assertIsDisplayed()
        TestShots.take("morning-question-time-gone")
    }
}
