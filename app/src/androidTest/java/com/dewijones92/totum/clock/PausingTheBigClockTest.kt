package com.dewijones92.totum.clock

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.R
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.LOCKED_SHEET_TAG
import com.dewijones92.totum.ui.common.UNLOCK_ICON_TAG
import com.dewijones92.totum.ui.common.UNLOCK_WORDS_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PausingTheBigClockTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun clockWith(vararg others: ClockTimer, locked: Boolean = false, dim: Boolean = false) = ClockInATest(
        ClockMemory(timers = listOf(ClockInATest.running(12.0)) + others, choices = ClockChoices(dim = dim)),
        locked,
    )

    private fun show(test: ClockInATest, size: DpSize? = null, letters: Float = 1f) {
        compose.setContent { On(size, letters) { BigView(BigOf.Timer(MEAL), test.clock, BigDoors({})) } }
        compose.waitForIdle()
    }

    @Composable
    private fun On(size: DpSize?, letters: Float, content: @Composable () -> Unit) {
        val larger = @Composable {
            CompositionLocalProvider(
                LocalDensity provides Density(LocalDensity.current.density, letters),
                content = content,
            )
        }
        if (size == null) {
            larger()
        } else {
            DeviceConfigurationOverride(DeviceConfigurationOverride.ForcedSize(size), larger)
        }
    }

    private fun ClockInATest.meal() = requireNotNull(clock.view.value.timer(MEAL))

    private fun ClockInATest.ask(ask: TimerAsk) = clock.tell(ClockEvent.Timer(MEAL, ask), "test")

    private fun words(tag: String, expected: String) =
        compose.onNodeWithTag(tag).assertTextContains(expected, substring = true)

    private fun holdFor(tag: String, ms: Long) = compose.onNodeWithTag(tag).performTouchInput {
        down(center)
        advanceEventTime(ms)
        up()
    }

    @Test
    fun aTapOnTheDiscPausesAndGoesOn() {
        val test = clockWith()
        show(test)
        TestShots.take("pause-running")
        compose.onNodeWithTag(DISC_TAG).performClick()
        compose.waitForIdle()
        assertFalse(test.meal().running)
        words(PAUSED_WORDS_TAG, "Paused for 0:00")
        words(ENDS_AT_TAG, "if it goes on now")
        TestShots.take("pause-paused")
        compose.onNodeWithTag(DISC_TAG).performClick()
        compose.waitForIdle()
        assertTrue(test.meal().running)
    }

    @Test
    fun aHoldOnTheDiscThatIsLetGoEarlyDoesNotPause() {
        val test = clockWith()
        show(test)
        holdFor(DISC_TAG, ms = 1_500)
        compose.waitForIdle()
        assertTrue(test.meal().running)
        assertFalse(test.padlock.locked.value)
    }

    @Test
    fun whileAnEndSoundsATapOnTheDiscOnlyStopsTheSound() {
        val test = clockWith(ClockInATest.running(1.0, id = "eggs"))
        test.elapsedMs += TimerLengths.MINUTE_MS
        test.clock.tell(ClockEvent.Look, "test")
        show(test)
        compose.onNodeWithTag(DISC_TAG).performTouchInput { click() }
        compose.waitForIdle()
        assertTrue(test.clock.sounding.value.isEmpty())
        assertTrue(test.meal().running)
        compose.onNodeWithTag(DISC_TAG).performClick()
        compose.waitForIdle()
        assertFalse(test.meal().running)
    }

    @Test
    fun pausedForAWhileItSaysWhenItGoesOn() {
        val test = clockWith()
        show(test)
        compose.onNodeWithTag(MORE_TAG).performScrollTo().performClick()
        compose.waitForIdle()
        TestShots.take("pause-more")
        compose.onNodeWithTag("$PAUSE_FOR_TAG-2").performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(2 * TimerLengths.MINUTE_MS, test.meal().goesOnInMs(test.now()))
        words(PAUSED_WORDS_TAG, "Goes on in 2:00")
        assertTrue(compose.onAllNodesWithTag(MORE_SHEET_TAG).fetchSemanticsNodes().isEmpty())
        TestShots.take("pause-goes-on")
        test.elapsedMs += 2 * TimerLengths.MINUTE_MS
        compose.waitUntil(WAITS_MS) { test.meal().running }
    }

    @Test
    fun pausedOnAPhoneOnItsSide() {
        val test = clockWith()
        test.ask(TimerAsk.PauseFor(5 * TimerLengths.MINUTE_MS))
        show(test, PHONE_SIDEWAYS)
        compose.onNodeWithTag(DISC_TAG).assertIsDisplayed()
        TestShots.take("pause-goes-on-phone-sideways")
    }

    @Test
    fun pausedOnATabletOnItsSideInTheDark() {
        val test = clockWith(dim = true)
        test.ask(TimerAsk.Pause)
        show(test, TABLET_SIDEWAYS)
        compose.onNodeWithTag(DISC_TAG).assertIsDisplayed()
        TestShots.take("pause-paused-tablet-sideways")
    }

    @Test
    fun theLargestLettersReachEverythingBehindMore() {
        val test = clockWith(ClockInATest.running(3.0, id = "eggs"))
        test.ask(TimerAsk.PauseFor(5 * TimerLengths.MINUTE_MS))
        show(test, letters = LARGEST)
        TestShots.take("pause-goes-on-largest-letters")
        compose.onNodeWithTag(MORE_TAG).performScrollTo().performClick()
        listOf(STAY_PAUSED_TAG, TAKE_TAG, ADD_FIVE_TAG, SET_TO_TAG, UNTIL_TAG, PAUSE_ALL_TAG, FINISH_TAG).forEach {
            compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed()
        }
        TestShots.take("pause-more-largest-letters")
        compose.onNodeWithTag(STAY_PAUSED_TAG).performScrollTo().performClick()
        assertNull(test.meal().goesOnInMs(test.now()))
        assertFalse(test.meal().running)
    }

    @Test
    fun aMinuteLessAndFinishedEarly() {
        val test = clockWith()
        show(test)
        compose.onNodeWithTag(MORE_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(TAKE_TAG).performScrollTo().performClick()
        words(MORE_TITLE_TAG, "11:00")
        compose.onNodeWithTag(ADD_FIVE_TAG).performScrollTo().performClick()
        words(MORE_TITLE_TAG, "16:00")
        compose.onNodeWithTag(FINISH_TAG).performScrollTo().performClick()
        compose.waitForIdle()
        words(ENDED_WORDS_TAG, "Finished with 16 min to spare")
        words(AGO_TAG, "just now")
        assertTrue(test.clock.sounding.value.isEmpty())
        TestShots.take("pause-finished-early")
        assertEquals(EndedHow.EARLY, (test.clock.view.value.past.single() as PastRun.OfTimer).how)
    }

    @Test
    fun aHoldUnderThePadlockPausesAndStaysLocked() {
        val test = clockWith(locked = true)
        show(test, TABLET_SIDEWAYS)
        compose.onNodeWithTag(LOCKED_SHEET_TAG).performTouchInput { click(topLeft) }
        compose.waitForIdle()
        compose.onNodeWithTag(HELD_PAUSE_TAG).assertIsDisplayed()
        compose.onNodeWithTag(UNLOCK_ICON_TAG).assertIsDisplayed()
        holdFor(HELD_PAUSE_TAG, ms = 1_000)
        compose.waitForIdle()
        assertTrue("a short hold paused it", test.meal().running)
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag(HELD_PAUSE_TAG).performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(HALF_THE_HOLD_MS)
        words(UNLOCK_WORDS_TAG, "Keep holding: 2")
        TestShots.take("pause-locked-half-held-tablet-sideways")
        compose.mainClock.advanceTimeBy(HALF_THE_HOLD_MS)
        compose.onNodeWithTag(HELD_PAUSE_TAG).performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertFalse(test.meal().running)
        assertTrue(test.padlock.locked.value)
        TestShots.take("pause-locked-paused-tablet-sideways")
        holdFor(HELD_PAUSE_TAG, ms = 3_500)
        compose.waitForIdle()
        assertTrue(test.meal().running)
        assertTrue(test.padlock.locked.value)
    }

    @Test
    fun theLockedClockOnAPhone() {
        val test = clockWith(locked = true)
        test.ask(TimerAsk.Pause)
        show(test)
        compose.onNodeWithTag(HELD_PAUSE_TAG).assertIsDisplayed()
        TestShots.take("pause-locked-phone")
    }

    @Test
    fun whatEndedLatelyIsShownStartedAgainEmptiedAndPutBack() {
        val test = clockWith(ClockInATest.running(3.0, id = "eggs").copy(face = Face("Eggs", "🥚")))
        test.elapsedMs += TimerLengths.MINUTE_MS
        test.ask(TimerAsk.Finish)
        test.clock.tell(ClockEvent.OnStopwatch(StopwatchAsk.START), "test")
        test.elapsedMs += 90_000
        test.clock.tell(ClockEvent.KeepStopwatch, "test")
        test.elapsedMs += 60_000
        test.clock.tell(ClockEvent.Look, "test")
        val opened = mutableListOf<BigOf?>()
        compose.setContent { TotumTheme { ClockScreen(test.clock, {}, opened::add, Modifier.fillMaxSize()) } }
        compose.onNodeWithTag(PAST_EMPTY_TAG).performScrollTo()
        TestShots.take("pause-what-ended-lately")
        val before = test.clock.view.value.past
        assertEquals(3, before.size)
        compose.onNodeWithTag(PAST_EMPTY_TAG).performClick()
        compose.waitForIdle()
        assertTrue(test.clock.view.value.past.isEmpty())
        compose.onNodeWithText(compose.activity.getString(R.string.clock_undo)).performClick()
        compose.waitForIdle()
        assertEquals(before, test.clock.view.value.past)
        compose.onNodeWithTag("$PAST_AGAIN_TAG-$MEAL 0").performScrollTo().performClick()
        val again = test.clock.view.value.timers.last()
        assertEquals(20 * TimerLengths.MINUTE_MS, again.lengthMs)
        assertEquals(listOf<BigOf?>(BigOf.Timer(again.id)), opened)
    }

    @Test
    fun theListAndSeveralTimersOnATabletOnItsSide() {
        val test = clockWith(ClockInATest.running(8.0, id = "eggs").copy(face = Face("Eggs", "🥚")))
        test.clock.tell(ClockEvent.PauseAll, "test")
        compose.setContent { On(TABLET_SIDEWAYS, 1f) { TotumTheme { ClockScreen(test.clock, {}, {}) } } }
        compose.onNodeWithTag(GO_ON_ALL_TAG).performScrollTo()
        TestShots.take("pause-all-page-tablet-sideways")
        compose.onNodeWithTag(GO_ON_ALL_TAG).performClick()
        assertTrue(test.clock.view.value.timers.all { it.running })
    }

    @Test
    fun lapsAreMarkedAndTheLastIsTakenBack() {
        val laps = Stopwatch(StopwatchState.Paused(70_000), listOf(10_000, 45_000, 70_000))
        val test = ClockInATest(ClockMemory(stopwatch = laps))
        compose.setContent { TotumTheme { ClockScreen(test.clock, {}, {}, Modifier.fillMaxSize()) } }
        compose.onNodeWithTag("$PART_TAG-STOPWATCH").performClick()
        words("$LAP_TAG-1", "quickest")
        words("$LAP_TAG-2", "slowest")
        words(LAP_AVERAGE_TAG, "0:23.3")
        TestShots.take("pause-laps")
        compose.onNodeWithTag(STOPWATCH_LAP_BACK_TAG).performScrollTo().performClick()
        assertEquals(2, test.clock.view.value.stopwatch.laps.size)
    }

    private companion object {
        const val MEAL = "meal"
        const val LARGEST = 2f
        const val HALF_THE_HOLD_MS = 1_600L
        const val WAITS_MS = 5_000L
        val PHONE_SIDEWAYS = DpSize(860.dp, 400.dp)
        val TABLET_SIDEWAYS = DpSize(1280.dp, 800.dp)
    }
}
