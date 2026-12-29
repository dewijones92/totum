package com.dewijones92.totum.dailyalarms

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.support.KeyboardOnTheScreen
import com.dewijones92.totum.support.TypedTime
import com.dewijones92.totum.theme.TotumTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class QuickAlarmScreenTest {

    @get:Rule(order = KeyboardOnTheScreen.BEFORE_THE_PAGE)
    val keyboard = KeyboardOnTheScreen()

    @get:Rule
    val composeTestRule = createComposeRule()

    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 10, 5)
    private val set = mutableListOf<Pair<String, LocalTime>>()
    private val rotation = StateRestorationTester(composeTestRule)
    private val typed = TypedTime(composeTestRule, keyboard)
    private val button get() = composeTestRule.onNodeWithTag(QUICK_SET_TAG).performScrollTo()

    private lateinit var instant: Instant

    private fun screenAt(hour: Int, minute: Int): DailyAlarmController {
        instant = ZonedDateTime.of(monday.atTime(hour, minute), zone).toInstant()
        val alarms =
            DailyAlarmController(InMemoryDailyAlarmStore(), NoDailyAlarmPorts, clock = { instant }, zone = { zone })
        val actions = QuickPresetActions(
            add = { alarms.addPreset(it, "test") },
            rename = { old, new -> alarms.renamePreset(old, new, "test") },
            delete = { alarms.deletePreset(it, "test") },
        )
        rotation.setContent {
            val view by alarms.view.collectAsState()
            TotumTheme {
                QuickAlarmScreen(view.presets, alarms::localNow, actions) { title, time ->
                    set += title to time
                    alarms.setQuickAlarm(title, time, "test")
                }
            }
        }
        return alarms
    }

    @Test
    fun theStairsAreChosenAndOneTapSetsTheAlarmAQuarterOfAnHourAhead() {
        val alarms = screenAt(9, 11)

        composeTestRule.onNodeWithText("✅ ${QuickPresets.STAIRS}").assertIsDisplayed()
        composeTestRule.onNodeWithTag(QUICK_SET_TAG).performScrollTo().performClick()

        val once = alarms.view.value.oneOffs.single()
        assertEquals(QuickPresets.STAIRS, once.label)
        assertEquals(DayState.Set(monday, LocalTime.of(9, 26)), alarms.view.value.state(once.id))
    }

    @Test
    fun leftOpenItCountsDownToTheSameTimeAndThenSaysTomorrow() {
        screenAt(9, 11)
        val words = composeTestRule.onNodeWithTag(QUICK_WHEN_TAG)
        words.assertTextEquals("⏰ Rings 09:26 today, in 15 min")

        minutesPass(5)
        words.assertTextEquals("⏰ Rings 09:26 today, in 10 min")

        minutesPass(11)
        words.assertTextContains("09:26 tomorrow", substring = true)
        button.assertTextContains("09:26", substring = true)
    }

    private fun minutesPass(minutes: Long) {
        instant += Duration.ofMinutes(minutes)
        composeTestRule.mainClock.advanceTimeBy(Duration.ofMinutes(1).toMillis())
    }

    @Test
    fun aNewPresetIsChosenStraightAwayAndUsedForTheAlarm() {
        val alarms = screenAt(9, 11)

        composeTestRule.onNodeWithTag(QUICK_ADD_PRESET_TAG).performClick()
        composeTestRule.onNodeWithTag(QUICK_PRESET_NAME_TAG).performTextInput("💧 Drink water")
        saveThePreset()
        composeTestRule.onNodeWithTag(QUICK_SET_TAG).performScrollTo().performClick()

        assertEquals("💧 Drink water", alarms.view.value.oneOffs.single().label)
        assertEquals(listOf("💧 Drink water", QuickPresets.STAIRS), alarms.view.value.presets)
    }

    @Test
    fun aLongPressRenamesOrDeletesAPreset() {
        val alarms = screenAt(9, 11)

        composeTestRule.onNodeWithTag(quickPresetTag(QuickPresets.STAIRS)).performTouchInput { longClick() }
        composeTestRule.onNodeWithTag(QUICK_PRESET_NAME_TAG).performTextReplacement("🏃 Stairs ×10")
        saveThePreset()
        assertEquals(listOf("🏃 Stairs ×10"), alarms.view.value.presets)

        composeTestRule.onNodeWithTag(quickPresetTag("🏃 Stairs ×10")).performTouchInput { longClick() }
        composeTestRule.onNodeWithTag(QUICK_PRESET_DELETE_TAG).performClick()
        assertEquals(emptyList<String>(), alarms.view.value.presets)
    }

    private fun saveThePreset() {
        keyboard.waitUntilUp(composeTestRule)
        composeTestRule.onNodeWithTag(QUICK_PRESET_SAVE_TAG).performClick()
        keyboard.waitUntilGone(composeTestRule)
    }

    @Test
    fun whileTheTypedHoursAre25NoTimeIsNamedAndNoneCanBeSet() {
        screenAt(9, 11)
        typed.typeInstead()

        typed.typeHours("25")

        assertNoTimeIsOffered()
    }

    @Test
    fun whileTheTypedMinutesAre75NoTimeIsNamedAndNoneCanBeSet() {
        screenAt(9, 11)
        typed.typeInstead()

        typed.otherField()
        typed.typeMinutes("75")

        assertNoTimeIsOffered()
    }

    @Test
    fun anEmptiedFieldCountsAsNoughtAndTheButtonSaysSo() {
        screenAt(9, 11)
        typed.typeInstead()

        typed.typeHours("")

        button.assertIsEnabled().assertTextContains("00:26", substring = true).performClick()
        assertEquals(listOf(LocalTime.of(0, 26)), set.map { it.second })
    }

    @Test
    fun after25TheDialAndTheButtonAgreeOnTheTime() {
        screenAt(9, 11)
        typed.typeInstead()
        typed.typeHours("2")
        typed.typeHours("25")

        typed.backToTheDial()

        typed.assertTheDialSays("02")
        button.assertIsEnabled().assertTextContains("02:26", substring = true).performClick()
        assertEquals(listOf(LocalTime.of(2, 26)), set.map { it.second })
    }

    @Test
    fun aTimeThatIsTypedIsNamedAndSet() {
        screenAt(9, 11)
        typed.typeInstead()

        typed.typeHours("17")

        keyboard.assertItLeavesFree(composeTestRule, button)
        button.assertIsEnabled().assertTextContains("17:26", substring = true).performClick()
        assertEquals(listOf(LocalTime.of(17, 26)), set.map { it.second })
    }

    @Test
    fun a25DoesNotComeBackBesideAnotherHourAfterARotation() {
        screenAt(9, 11)
        typed.typeInstead()
        typed.typeHours("25")

        rotation.emulateSavedInstanceStateRestore()

        typed.assertTheHoursSay("09")
        button.assertIsEnabled().assertTextContains("09:26", substring = true)
    }

    private fun assertNoTimeIsOffered() {
        val words = InstrumentationRegistry.getInstrumentation().targetContext
        button.assertIsNotEnabled().assertTextEquals(words.getString(R.string.oneoff_set)).performClick()
        composeTestRule.onNodeWithText(words.getString(R.string.oneoff_pick_time)).assertExists()
        assertEquals(emptyList<Pair<String, LocalTime>>(), set)
    }
}
