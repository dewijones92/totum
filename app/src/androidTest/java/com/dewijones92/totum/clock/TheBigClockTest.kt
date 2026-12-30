package com.dewijones92.totum.clock

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ForcedSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.support.keepsScreenOn
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.common.LOCKED_SHEET_TAG
import com.dewijones92.totum.ui.common.UNLOCK_ICON_TAG
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TheBigClockTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val opened = mutableListOf<BigOf?>()

    private fun show(
        test: ClockInATest,
        big: BigOf = MEAL,
        size: DpSize? = null,
        letters: Float = 1f,
    ) {
        compose.setContent { On(size, letters) { BigView(big, test.clock, BigDoors(opened::add)) } }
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

    private fun meal(leftMinutes: Double, choices: ClockChoices = ClockChoices(), vararg others: ClockTimer) =
        ClockMemory(timers = listOf(ClockInATest.running(leftMinutes)) + others, choices = choices)

    private fun digits(expected: String) = compose.onNodeWithTag(BIG_DIGITS_TAG).assertTextEquals(expected)

    private fun ended(locked: Boolean = false) = ClockInATest(meal(MINUTE_LEFT), locked).also {
        it.elapsedMs += TimerLengths.MINUTE_MS
        it.clock.tell(ClockEvent.Look, "test")
    }

    @Test
    fun plentyOfTimeUpright() {
        show(ClockInATest(meal(17.0)))
        digits("17:00")
        assertTrue(compose.activity.keepsScreenOn())
        TestShots.take("big-plenty-upright")
    }

    @Test
    fun underHalfOnAPhoneOnItsSide() {
        show(ClockInATest(meal(8.5)), size = PHONE_SIDEWAYS)
        digits("8:30")
        TestShots.take("big-under-half-phone-sideways")
    }

    @Test
    fun nearlyOverOnATabletOnItsSideWithAnotherTimer() {
        val eggs = ClockInATest.running(3.0, ofMinutes = 6, id = "eggs").copy(face = Face("Eggs", "🥚"))
        show(ClockInATest(meal(4.0, ClockChoices(), eggs)), size = TABLET_SIDEWAYS)
        compose.onNodeWithTag("$OTHER_TIMER_TAG-eggs").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(listOf<BigOf?>(BigOf.Timer("eggs")), opened)
        TestShots.take("big-nearly-over-tablet-sideways")
    }

    @Test
    fun theLargestLettersStillHaveRoom() {
        show(ClockInATest(meal(12.0)), letters = LARGEST)
        listOf(PAUSE_TAG, MORE_TAG, SCREEN_ON_TAG, LOCK_TAG).forEach {
            compose.onNodeWithTag(it).performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag(BIG_DIGITS_TAG).performScrollTo()
        TestShots.take("big-largest-letters")
    }

    @Test
    fun aReadyMadeTimerWaitsForOneBigStart() {
        val test = ClockInATest()
        show(test, BigOf.Ready(ReadyTimer.MEAL_ID))
        digits("20:00")
        TestShots.take("big-ready")
        compose.onNodeWithTag(BIG_START_TAG).performScrollTo().performClick()
        val started = test.clock.view.value.timers.single()
        assertEquals(20 * TimerLengths.MINUTE_MS, started.leftMs(test.now()))
        assertEquals(listOf<BigOf?>(BigOf.Timer(started.id)), opened)
    }

    @Test
    fun theEndIsASmilingSunAndATapAnywhereStopsTheSound() {
        val test = ended()
        show(test)
        compose.onNodeWithTag(ENDED_WORDS_TAG, useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag(STOP_HINT_TAG, useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("big-end-sounding")
        compose.onNodeWithTag(BIG_VIEW_TAG).performTouchInput { click(topCenter.copy(y = NEAR_THE_EDGE)) }
        compose.waitForIdle()
        assertTrue(test.clock.sounding.value.isEmpty())
        assertEquals(1, test.hushed)
        compose.onNodeWithTag(ENDED_WORDS_TAG).assertIsDisplayed()
    }

    @Test
    fun whileLockedNoTapChangesAnythingAndTheScreenStaysOn() {
        val test = ClockInATest(meal(15.0, ClockChoices(keepScreenOn = false)), locked = true)
        show(test)
        assertTrue(compose.activity.keepsScreenOn())
        assertTrue(compose.onAllNodesWithTag(PAUSE_TAG).fetchSemanticsNodes().isEmpty())
        val before = test.clock.view.value
        compose.onNodeWithTag(LOCKED_SHEET_TAG).performTouchInput {
            for (x in 1..TAPS) {
                for (y in 1..TAPS) click(Offset(width * x / (TAPS + 1f), height * y / (TAPS + 1f)))
            }
        }
        compose.activity.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
        assertFalse("back left the locked clock", compose.activity.isFinishing)
        compose.onNodeWithTag(BIG_VIEW_TAG).assertIsDisplayed()
        assertEquals(before, test.clock.view.value)
        assertEquals(emptyList<BigOf?>(), opened)
        assertTrue(test.padlock.locked.value)
        TestShots.take("big-locked")
    }

    @Test
    fun whileLockedTheEndSaysHowToStopTheSoundAndAHoldDoesIt() {
        val test = ended(locked = true)
        show(test)
        compose.onNodeWithTag(STOP_HINT_TAG).assertIsDisplayed()
        compose.onNodeWithTag(UNLOCK_ICON_TAG).assertIsDisplayed()
        TestShots.take("big-end-locked")
        compose.mainClock.advanceTimeBy(LONG_AFTER_MS)
        compose.onNodeWithTag(UNLOCK_ICON_TAG).assertIsDisplayed()
        compose.onNodeWithTag(LOCKED_SHEET_TAG).performTouchInput { click(topLeft) }
        assertEquals(setOf("meal"), test.clock.sounding.value)
        compose.onNodeWithTag(UNLOCK_ICON_TAG).performTouchInput {
            down(center)
            advanceEventTime(HELD_MS)
            up()
        }
        compose.waitForIdle()
        assertFalse(test.padlock.locked.value)
    }

    @Test
    fun theLightBulbAndTheMoonAreRemembered() {
        val test = ClockInATest(meal(15.0))
        show(test)
        compose.onNodeWithTag(SCREEN_ON_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(DIM_TAG).performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals(ClockChoices(keepScreenOn = false, dim = true), test.clock.view.value.choices)
        assertFalse(compose.activity.keepsScreenOn())
        assertTrue(compose.activity.window.attributes.screenBrightness in 0f..DIMMED)
        TestShots.take("big-dim")
    }

    @Test
    fun theBigClockAndTheBigStopwatch() {
        val ran = ClockMemory(stopwatch = Stopwatch(StopwatchState.Paused(83_400), listOf(40_000, 83_400)))
        show(ClockInATest(ran), BigOf.Stopwatch, size = PHONE_SIDEWAYS)
        digits("1:23.4")
        TestShots.take("big-stopwatch")
    }

    @Test
    fun theBigClock() {
        show(ClockInATest(), BigOf.Clock, size = TABLET_SIDEWAYS)
        compose.onNodeWithTag(BIG_DIGITS_TAG).assertIsDisplayed()
        TestShots.take("big-clock")
    }

    @Test
    fun aLengthIsTypedAndStarted() {
        val test = ClockInATest()
        compose.setContent {
            TotumTheme { ClockScreen(test.clock, onBack = {}, onBig = opened::add, Modifier.fillMaxSize()) }
        }
        TestShots.take("page-upright")
        compose.onNodeWithTag("$SETTER_TAG-MINUTES").performScrollTo().performTextInput("12")
        compose.onNodeWithTag("$SETTER_TAG-SECONDS-more").performClick()
        compose.onNodeWithTag(START_TAG).performScrollTo().performClick()
        val started = test.clock.view.value.timers.single()
        assertEquals(12 * TimerLengths.MINUTE_MS + TimerLengths.SECOND_MS, started.lengthMs)
        assertEquals(listOf<BigOf?>(BigOf.Timer(started.id)), opened)
    }

    @Test
    fun theNumberShownIsAlwaysTheLengthThatStarts() {
        val test = ClockInATest()
        compose.setContent {
            TotumTheme { ClockScreen(test.clock, onBack = {}, onBig = opened::add, Modifier.fillMaxSize()) }
        }
        val minutes = compose.onNodeWithTag("$SETTER_TAG-MINUTES").performScrollTo()
        minutes.performTextInput("12")
        repeat(3) { compose.onNodeWithTag("$SETTER_TAG-MINUTES-more").performClick() }
        minutes.assertTextContains("15")
        minutes.performTextReplacement("75")
        minutes.assertTextContains("59")
        compose.onNodeWithTag(START_TAG).performScrollTo().performClick()
        assertEquals(59 * TimerLengths.MINUTE_MS, test.clock.view.value.timers.single().lengthMs)
    }

    @Test
    fun aTimerTooManySaysSoAndKeepsWhatWasTyped() {
        val kept = List(ClockMachine.MOST_READY) { ReadyTimer("r$it", Face("n$it"), TimerLengths.MINUTE_MS) }
        val test = ClockInATest(ClockMemory(ready = kept))
        compose.setContent {
            TotumTheme { ClockScreen(test.clock, onBack = {}, onBig = opened::add, Modifier.fillMaxSize()) }
        }
        compose.onNodeWithTag(KEEP_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(NAME_TAG).performTextInput("Soup")
        compose.onNodeWithTag(SAVE_TAG).performClick()
        compose.onNodeWithTag(NAME_TAG).assertTextContains("Soup")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        compose.onNodeWithText(context.getString(R.string.clock_not_kept, ClockMachine.MOST_READY)).assertExists()
    }

    @Test
    fun aRunningTimerIsSetToAnyTimeLeft() {
        val test = ClockInATest(meal(15.0))
        show(test)
        compose.onNodeWithTag(MORE_TAG).performScrollTo().performClick()
        compose.onNodeWithTag(SET_TO_TAG).performScrollTo().performClick()
        compose.onNodeWithTag("$SETTER_TAG-MINUTES").performTextInput("45")
        compose.waitForIdle()
        TestShots.take("big-set-to")
        compose.onNodeWithTag(SET_IT_TAG).performClick()
        compose.waitForIdle()
        assertEquals(45 * TimerLengths.MINUTE_MS, test.clock.view.value.timers.single().leftMs(test.now()))
        digits("45:00")
    }

    @Test
    fun aLockedClockOffersNothingToChangeOnItsPage() {
        val test = ClockInATest(meal(15.0), locked = true)
        compose.setContent { TotumTheme { ClockScreen(test.clock, onBack = {}, onBig = opened::add) } }
        assertTrue(compose.onAllNodesWithTag(START_TAG).fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag(LOCKED_OPEN_TAG).performClick()
        assertEquals(listOf<BigOf?>(MEAL), opened)
    }

    @Test
    fun thePageOnATabletOnItsSide() {
        val eggs = ClockInATest.running(3.0, ofMinutes = 6, id = "eggs").copy(face = Face("Eggs", "🥚"))
        val test = ClockInATest(meal(12.0, ClockChoices(), eggs))
        compose.setContent {
            On(TABLET_SIDEWAYS, 1f) { TotumTheme { ClockScreen(test.clock, onBack = {}, onBig = opened::add) } }
        }
        compose.onNodeWithTag("$GOING_TAG-eggs").assertIsDisplayed()
        TestShots.take("page-tablet-sideways")
        assertNull(test.clock.view.value.timer("gone"))
    }

    private companion object {
        val MEAL = BigOf.Timer("meal")
        val PHONE_SIDEWAYS = DpSize(860.dp, 400.dp)
        val TABLET_SIDEWAYS = DpSize(1280.dp, 800.dp)
        const val MINUTE_LEFT = 1.0
        const val LARGEST = 2f
        const val NEAR_THE_EDGE = 150f
        const val TAPS = 5
        const val HELD_MS = 3_500L
        const val LONG_AFTER_MS = 60_000L
        const val DIMMED = 0.1f
    }
}
