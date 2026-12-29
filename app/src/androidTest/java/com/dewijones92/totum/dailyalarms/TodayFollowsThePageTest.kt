package com.dewijones92.totum.dailyalarms

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.support.KeyboardOnTheScreen
import com.dewijones92.totum.support.TypedTime
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

class TodayFollowsThePageTest {

    @get:Rule(order = KeyboardOnTheScreen.BEFORE_THE_PAGE)
    val keyboard = KeyboardOnTheScreen()

    @get:Rule
    val composeTestRule = createComposeRule()

    private val zone = ZoneId.of("Europe/London")
    private val monday = LocalDate.of(2026, 10, 5)
    private val halfFive = LocalTime.of(17, 30)
    private val pickup = DailyAlarm("pickup", enabled = true)
    private val typed = TypedTime(composeTestRule, keyboard)
    private val app = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var alarms: DailyAlarmController

    private fun pageAt(hour: Int, alarm: DailyAlarm, today: DayState = DayState.Idle) {
        val instant = ZonedDateTime.of(monday.atTime(hour, 0), zone).toInstant()
        val store = InMemoryDailyAlarmStore(listOf(alarm), mapOf(alarm.id to today))
        alarms = DailyAlarmController(store, NoDailyAlarmPorts, clock = { instant }, zone = { zone })
        composeTestRule.setContent { TotumTheme { DailyAlarmsScreen(alarms, onBack = {}) } }
    }

    private fun tap(tag: String) = composeTestRule.onNodeWithTag(tag).performScrollTo().performClick()

    private fun assertTheCardSays(words: Int, vararg with: Any) {
        composeTestRule.onNodeWithText(app.getString(words, *with)).performScrollTo().assertIsDisplayed()
    }

    private fun assertToday(state: DayState, id: String = "pickup") = assertEquals(state, alarms.view.value.state(id))

    @Test
    fun switchedOnAfterItsLastAskItIsSetAndTheCardSaysWhyItDidNotAsk() {
        pageAt(hour = 17, DailyAlarm("pickup"))

        tap("dailyalarm-enabled-pickup")

        assertToday(DayState.Set(monday, halfFive, byItself = true))
        assertTheCardSays(R.string.dailyalarm_today_set_no_ask, "17:30")
        TestShots.take("alarm-set-without-asking")
    }

    @Test
    fun setByItselfBeforeItsLastAskTheCardDoesNotSayThatOneHasGone() {
        pageAt(hour = 7, pickup, DayState.Set(monday, LocalTime.of(9, 0), byItself = true))

        assertTheCardSays(R.string.dailyalarm_today_set, "09:00")
    }

    @Test
    fun aQuestionOnADaySwitchedOffCanBeAnsweredNo() {
        val off = pickup.copy(days = pickup.days - DayOfWeek.MONDAY)
        pageAt(hour = 10, off, DayState.Asking(monday, asks = 1))
        assertTheCardSays(R.string.dailyalarm_today_answer_now)

        tap("dailyalarm-today-no-pickup")

        assertToday(DayState.Done(monday, Outcome.DECLINED))
    }

    @Test
    fun todaysDaySwitchedOffKeepsAnAnsweredAlarmAndTheCardSaysSo() {
        pageAt(hour = 10, pickup, DayState.Set(monday, halfFive))

        tap("dailyalarm-day-pickup-MONDAY")

        composeTestRule.onNodeWithTag("dailyalarm-day-pickup-MONDAY").assertIsOff()
        assertToday(DayState.Set(monday, halfFive))
        assertTheCardSays(R.string.dailyalarm_today_set_off_day, "17:30", "Monday")
        TestShots.take("alarm-still-set-on-a-day-switched-off")
    }

    @Test
    fun todaysDaySwitchedOffEndsAReminderNobodyChoseAndSwitchedOnBringsItBack() {
        val nine = LocalTime.of(21, 0)
        pageAt(hour = 10, DailyAlarm.FRIDGE, DayState.Set(monday, nine, byItself = true))

        tap("dailyalarm-day-fridge-MONDAY")
        assertToday(DayState.Idle, "fridge")
        assertTheCardSays(R.string.reminder_today_not)
        TestShots.take("reminder-day-switched-off")

        tap("dailyalarm-day-fridge-MONDAY")
        assertToday(DayState.Set(monday, nine, byItself = true), "fridge")
    }

    @Test
    fun aReminderAskedForTodayStaysWhenItsDayIsSwitchedOffAndTheCardSaysSo() {
        pageAt(hour = 10, DailyAlarm.FRIDGE, DayState.Set(monday, LocalTime.of(21, 0)))

        tap("dailyalarm-day-fridge-MONDAY")

        assertTheCardSays(R.string.reminder_today_set_off_day, "21:00", "Monday")
        TestShots.take("reminder-still-set-on-a-day-switched-off")
    }

    @Test
    fun aNewTimeForTodayMovesTodayAndOneThatHasGoneSaysSo() {
        pageAt(hour = 10, pickup, DayState.Set(monday, halfFive))
        tap("dailyalarm-edit-pickup")

        pickMondaysTime("18", "15")
        assertToday(DayState.Set(monday, LocalTime.of(18, 15)))
        assertTheCardSays(R.string.dailyalarm_today_set, "18:15")

        pickMondaysTime("09", "15")
        assertToday(
            DayState.Done(monday, Outcome.CANCELLED, gone = DayState.Set(monday, LocalTime.of(9, 15))),
        )
        assertTheCardSays(R.string.dailyalarm_today_gone, "09:15")
        TestShots.take("alarm-new-time-has-gone")

        pickMondaysTime("17", "30")
        assertToday(DayState.Set(monday, halfFive))
    }

    private fun pickMondaysTime(hours: String, minutes: String) {
        tap("dailyalarm-time-day-MONDAY")
        typed.typeInstead()
        typed.typeHours(hours)
        typed.otherField()
        typed.typeMinutes(minutes)
        typed.take()
    }

    @Test
    fun aLastAskBeforeTheFirstSaysThatItAsksOnce() {
        pageAt(hour = 7, pickup.copy(askAt = LocalTime.of(17, 0)))

        tap("dailyalarm-edit-pickup")

        composeTestRule.onNodeWithTag("dailyalarm-asks-once-pickup").performScrollTo().assertIsDisplayed()
        assertTheCardSays(R.string.dailyalarm_asks_once, "17:00")
        TestShots.take("alarm-asks-once")
    }

    @Test
    fun aSnoozedOneOffMovedOnThePageIsSetForItsNewTime() {
        val deploy = DailyAlarm.oneOff("once-1", "Deploy", monday, LocalTime.of(9, 59))
        val until = ZonedDateTime.of(monday.atTime(10, 5), zone).toInstant()
        pageAt(hour = 10, deploy, DayState.Snoozed(monday, LocalTime.of(9, 59), until))

        tap("oneoff-time-Deploy")
        typed.typeInstead()
        typed.typeHours("11")
        typed.take()

        assertToday(DayState.Set(monday, LocalTime.of(11, 59)), "once-1")
        assertTheCardSays(R.string.oneoff_row_set, app.getString(R.string.dailyalarm_board_today))
        TestShots.take("oneoff-moved-while-snoozed")
    }
}
