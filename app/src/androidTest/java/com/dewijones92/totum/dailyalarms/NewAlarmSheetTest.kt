package com.dewijones92.totum.dailyalarms

import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.view.inspector.WindowInspector
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.dewijones92.totum.R
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class NewAlarmSheetTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 10, 5)
    private val store = InMemoryDailyAlarmStore(recentTitles = listOf("Bins out"))

    private fun pageAt(hour: Int, minute: Int = 0): DailyAlarmController {
        val instant = ZonedDateTime.of(monday.atTime(hour, minute), zone).toInstant()
        val alarms = DailyAlarmController(store, NoDailyAlarmPorts, clock = { instant }, zone = { zone })
        composeTestRule.setContent { TotumTheme { DailyAlarmsScreen(alarms, onBack = {}, startWithNewAlarm = false) } }
        return alarms
    }

    @Test
    fun aTitleAndPlusFifteenMinutesSetsAOneOffAlarmThatIsListed() {
        val alarms = pageAt(hour = 18, minute = 47)

        composeTestRule.onNodeWithTag(NEW_ALARM_TAG).performClick()
        composeTestRule.onNodeWithText("+15 min").performScrollTo().performClick()
        composeTestRule.onNodeWithText("19:02", substring = true).assertExists()
        composeTestRule.onNodeWithTag(NEW_ALARM_TITLE_TAG).performTextInput("Deployed to production")
        composeTestRule.onNodeWithTag(NEW_ALARM_TITLE_TAG).assertTextContains("Deployed to production")
        closeTheKeyboard()
        composeTestRule.onNodeWithTag(NEW_ALARM_SET_TAG).performScrollTo().assertIsEnabled().performClick()
        awaitOneOff(alarms)

        val once = alarms.view.value.oneOffs.single()
        assertEquals("Deployed to production", once.label)
        assertEquals(DayState.Set(monday, LocalTime.of(19, 2)), alarms.view.value.state(once.id))
        composeTestRule.onNodeWithTag("oneoff-card-Deployed to production").assertExists()
    }

    @Test
    fun aRecentTitleFillsTheTitleInOneTap() {
        val alarms = pageAt(hour = 7)

        composeTestRule.onNodeWithTag(NEW_ALARM_TAG).performClick()
        composeTestRule.onNodeWithText("Bins out").performClick()
        composeTestRule.onNodeWithText("+1 h").performScrollTo().performClick()
        composeTestRule.onNodeWithTag(NEW_ALARM_SET_TAG).performScrollTo().performClick()
        awaitOneOff(alarms)

        assertEquals("Bins out", alarms.view.value.oneOffs.single().label)
    }

    private fun closeTheKeyboard() {
        val ime = WindowInsetsCompat.Type.ime()
        composeTestRule.runOnUiThread {
            val imm = composeTestRule.activity.getSystemService(InputMethodManager::class.java)
            WindowInspector.getGlobalWindowViews().forEach { root ->
                root.findFocus()?.let { focused ->
                    imm?.hideSoftInputFromWindow(focused.windowToken, 0)
                    focused.clearFocus()
                }
                root.windowInsetsController?.hide(WindowInsets.Type.ime())
            }
        }
        composeTestRule.waitUntil(KEYBOARD_WAIT_MS) {
            composeTestRule.runOnIdle {
                WindowInspector.getGlobalWindowViews().none { root ->
                    ViewCompat.getRootWindowInsets(root)?.isVisible(ime) == true
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    private fun awaitOneOff(alarms: DailyAlarmController) =
        composeTestRule.waitUntil(SAVE_WAIT_MS) { alarms.view.value.oneOffs.isNotEmpty() }

    @Test
    fun aTimeTodayThatHasGoneSaysSoBeforeSetIsTapped() {
        pageAt(hour = 18, minute = 47)
        composeTestRule.onNodeWithTag(NEW_ALARM_TAG).performClick()
        composeTestRule.onNodeWithText(words(R.string.oneoff_pick_time)).performScrollTo().performClick()
        composeTestRule.onNodeWithTag("time-picker-ok").performClick()

        composeTestRule.onNodeWithTag(NEW_ALARM_TODAY_TAG).performScrollTo().performClick()

        composeTestRule.onNodeWithTag(NEW_ALARM_SET_TAG).performScrollTo()
        composeTestRule.onNodeWithText(words(R.string.oneoff_gone)).assertIsDisplayed()
        TestShots.take("alarm-time-has-gone")
    }

    @Test
    fun theCalendarCanBeLeftWithoutPickingADay() {
        pageAt(hour = 7)
        composeTestRule.onNodeWithTag(NEW_ALARM_TAG).performClick()
        composeTestRule.onNodeWithText("+15 min").performScrollTo().performClick()
        composeTestRule.onNodeWithText("07:15", substring = true).assertExists()

        composeTestRule.onNodeWithTag(NEW_ALARM_PICK_DATE_TAG).performScrollTo().performClick()
        composeTestRule.onNodeWithTag("day-picker-ok").assertIsEnabled()
        TestShots.take("alarm-calendar")
        composeTestRule.onNodeWithTag("day-picker-cancel").performClick()

        composeTestRule.onNodeWithTag("day-picker-cancel").assertDoesNotExist()
        composeTestRule.onNodeWithText("07:15", substring = true).assertExists()
    }

    private fun words(id: Int) = composeTestRule.activity.getString(id)

    @Test
    fun setStaysOffUntilATimeIsChosen() {
        pageAt(hour = 7)

        composeTestRule.onNodeWithTag(NEW_ALARM_TAG).performClick()

        composeTestRule.onNodeWithTag(NEW_ALARM_SET_TAG).assertIsNotEnabled()
    }
}

private const val SAVE_WAIT_MS = 5_000L
private const val KEYBOARD_WAIT_MS = 5_000L
