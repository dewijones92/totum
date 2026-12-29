package com.dewijones92.totum.doors

import android.content.Intent
import android.provider.AlarmClock
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.dewijones92.totum.R
import com.dewijones92.totum.clock.ClockScreen
import com.dewijones92.totum.clock.FILLED_TAG
import com.dewijones92.totum.clock.START_TAG
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.settings.DOOR_TAG
import com.dewijones92.totum.ui.settings.ForOtherAppsScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WhatOtherAppsMayDoIsShownTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val container = FakeAppContainer()
    private val doors get() = container.appDoors

    private fun text(id: Int, vararg with: Any) = compose.activity.getString(id, *with)

    private fun knock(door: AppDoor, by: Entrance = door.entrance, fill: Intent.() -> Unit = {}) {
        val intent = Intent(door.knock).setComponent(by.on(compose.activity)).apply(fill)
        compose.runOnUiThread {
            doors.answer(compose.activity, intent) { Asker("org.example.automation", "An automation app") }
        }
    }

    @After
    fun nothingWaits() = FilledTimers.taken()

    @Test
    fun thePageSaysWhoAskedAndItsSwitchLetsThemSteer() {
        compose.setContent { TotumTheme { ForOtherAppsScreen(doors, onBack = {}) } }
        compose.onNodeWithText(text(R.string.doors_lately_none)).performScrollTo().assertIsDisplayed()
        knock(AppDoor.PAUSE)
        compose.onAllNodesWithText("⛔", substring = true).assertCountEquals(1)
        compose.onNodeWithText(text(R.string.door_why_steering_off)).performScrollTo().assertIsDisplayed()
        compose.onAllNodes(isToggleable())[STEERING].performScrollTo().performClick()
        assertTrue(doors.switches.choices.value.steering)
        knock(AppDoor.PAUSE)
        compose.onNodeWithText("✅", substring = true).performScrollTo()
            .assertTextContains("An automation app", substring = true)
        TestShots.take("other-apps-page")
        AppDoor.entries.forEach { compose.onNodeWithTag("$DOOR_TAG-$it").performScrollTo().assertIsDisplayed() }
        TestShots.take("other-apps-page-list")
    }

    @Test
    fun aRefusedCallSaysWhy() {
        compose.setContent { TotumTheme { ForOtherAppsScreen(doors, onBack = {}) } }
        repeat(DoorKeeper.MOST_FOR_A_DOOR + 1) { knock(AppDoor.DISMISS_TIMER) }
        knock(AppDoor.SLEEP_TIMER, by = Entrance.OPEN)
        knock(AppDoor.SET_TIMER) { putExtra(AlarmClock.EXTRA_LENGTH, 0) }
        container.clock.padlock.set(true, "a test")
        knock(AppDoor.SET_TIMER) { putExtra(AlarmClock.EXTRA_LENGTH, 90) }
        doors.switches.choose(DoorChoices(timers = false), "a test")
        knock(AppDoor.SET_TIMER) { putExtra(AlarmClock.EXTRA_LENGTH, 90) }
        container.kidLock.lock("a test")
        knock(AppDoor.SHOW_TIMERS)
        container.kidLock.unlock("a test")
        TestShots.take("other-apps-why-refused")
        listOf(
            R.string.door_why_kid_lock,
            R.string.door_why_timers_off,
            R.string.door_why_clock_locked,
            R.string.door_why_length,
            R.string.door_why_wrong_place,
            R.string.door_why_too_often,
        ).forEach { compose.onNodeWithText(text(it)).performScrollTo().assertIsDisplayed() }
        compose.onAllNodesWithText(text(R.string.door_why_nothing_rings)).assertCountEquals(DoorKeeper.MOST_FOR_A_DOOR)
    }

    @Test
    fun whatALinkFilledInWaitsForAPersonToStartIt() {
        FilledTimers.fill(Knock.FillTimer(1_200_000, "Eggs"))
        compose.setContent { TotumTheme { ClockScreen(container.clock, onBack = {}, onBig = {}) } }
        compose.onNodeWithTag(FILLED_TAG).assertTextContains("Eggs", substring = true)
        TestShots.take("other-apps-timer-filled-in")
        assertEquals(0, container.clock.view.value.timers.size)
        compose.onNodeWithTag(START_TAG).performScrollTo().performClick()
        val started = container.clock.view.value.timers.single()
        assertEquals("Eggs" to 1_200_000L, started.face.name to started.lengthMs)
    }

    @Test
    fun aTimerSaysWhichAppAskedForIt() {
        compose.setContent { TotumTheme { ClockScreen(container.clock, onBack = {}, onBig = {}) } }
        knock(AppDoor.SET_TIMER) {
            putExtra(AlarmClock.EXTRA_LENGTH, 1200).putExtra(AlarmClock.EXTRA_MESSAGE, "Eggs")
                .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        }
        compose.onNodeWithText(text(R.string.clock_asked_by, "An automation app")).assertIsDisplayed()
        TestShots.take("other-apps-timer-asked-for")
    }

    private companion object {
        const val STEERING = 1
    }
}
