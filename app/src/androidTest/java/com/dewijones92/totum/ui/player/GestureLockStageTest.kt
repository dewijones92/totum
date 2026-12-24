package com.dewijones92.totum.ui.player

import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.core.content.getSystemService
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GestureLockStageTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var player: ExoPlayer

    private var playing by mutableStateOf(false)
    private var swipesOff by mutableStateOf(false)

    private val paused = PlaybackState(
        itemId = MediaItemId("padlock"),
        title = "A very long title for a film that runs well past the middle of the stage, " +
            "so a badge drawn across it could not be missed",
        artist = "A channel",
        artworkUrl = null,
        kind = MediaKind.VIDEO,
        isPlaying = false,
        positionMs = 1_099_119,
        durationMs = 5_400_000,
        speed = 1f,
        hasVideo = true,
    )

    @Before
    fun setUp() {
        ChosenBrightness.forget()
        composeTestRule.runOnUiThread { player = ExoPlayer.Builder(composeTestRule.activity).build() }
    }

    @After
    fun tearDown() {
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.runOnUiThread { player.release() }
        ChosenBrightness.forget()
    }

    private fun show() {
        composeTestRule.setContent {
            TotumTheme {
                var locked by remember { mutableStateOf(false) }
                VideoStageWithControls(
                    state = paused.copy(isPlaying = playing),
                    player = player,
                    settings = VideoSettings.None,
                    fullscreen = true,
                    onToggleFullscreen = {},
                    onDismiss = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBackward = {},
                    onSeekForward = {},
                    lock = GestureLockControls(
                        locked = locked,
                        toggle = { locked = !locked },
                        takeTip = { false },
                        swipesOff = swipesOff,
                        toggleSwipes = { swipesOff = !swipesOff },
                    ),
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.autoAdvance = false
    }

    private fun seekBar() = composeTestRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

    private fun badge() = composeTestRule.onNodeWithTag(GESTURE_LOCK_BADGE_TAG, useUnmergedTree = true)

    /** The repo's existence check (StarAnythingTest): the collection fetch, not a node fetch. */
    private fun badgeExists(): Boolean = composeTestRule
        .onAllNodesWithTag(GESTURE_LOCK_BADGE_TAG, useUnmergedTree = true)
        .fetchSemanticsNodes()
        .isNotEmpty()

    private fun stage() = composeTestRule.onNodeWithTag(VIDEO_STAGE_TAG)

    private fun tapTheVideoAwayFromEveryControl() {
        stage().performTouchInput { click(Offset(width * EMPTY_SPOT_X, height * EMPTY_SPOT_Y)) }
        composeTestRule.mainClock.advanceTimeByFrame()
    }

    private fun holdOnTheStage(x: Float, y: Float, until: () -> Boolean) {
        stage().performTouchInput { down(Offset(width * x, height * y)) }
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_HOLD_MS)
        composeTestRule.waitUntil(WAIT_FOR_THE_HOLD_MS) { until() }
        stage().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeByFrame()
    }

    private fun swipeUpOnTheStage(x: Float) = swipeOnTheStage(x, from = SWIPE_START_Y, travel = -SWIPE_TRAVEL)

    private fun swipeDownOnTheStage(x: Float) =
        swipeOnTheStage(x, from = SWIPE_START_Y - SWIPE_TRAVEL, travel = SWIPE_TRAVEL)

    private fun swipeOnTheStage(x: Float, from: Float, travel: Float) {
        stage().performTouchInput {
            down(Offset(width * x, height * from))
            moveBy(Offset(0f, height * travel))
            up()
        }
        composeTestRule.mainClock.advanceTimeByFrame()
    }

    private fun swipesButton() = composeTestRule.onNodeWithTag(SWIPES_SWITCH_BUTTON_TAG)

    private fun swipesWords() = composeTestRule.onNodeWithTag(SWIPES_SWITCH_WORDS_TAG, useUnmergedTree = true)

    private fun holdTheSwipesButton(forMs: Long) {
        swipesButton().performTouchInput { down(center) }
        composeTestRule.mainClock.advanceTimeBy(forMs)
        swipesButton().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
    }

    private fun text(id: Int, vararg args: Any) = composeTestRule.activity.getString(id, *args)

    private fun windowBrightness() = composeTestRule.activity.window.attributes.screenBrightness

    private fun musicVolume(): Int {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        return context.getSystemService<AudioManager>()?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: -1
    }

    @Test
    fun aHoldLocksTheScreenAndACornerHoldUnlocksIt() {
        show()
        seekBar().assertExists()

        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertDoesNotExist()
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertExists()

        holdOnTheStage(EMPTY_SPOT_X, EMPTY_SPOT_Y) { badgeExists() }
        badge().assertIsDisplayed()
        seekBar().assertDoesNotExist()

        val volumeBefore = musicVolume()
        swipeUpOnTheStage(VOLUME_SIDE_X)
        assertEquals("a swipe on the volume half changed the volume while locked", volumeBefore, musicVolume())
        swipeUpOnTheStage(BRIGHTNESS_SIDE_X)
        assertEquals(
            "a swipe on the brightness half claimed the window brightness while locked",
            ChosenBrightness.FOLLOW_SYSTEM,
            composeTestRule.activity.window.attributes.screenBrightness,
            BRIGHTNESS_EXACT,
        )
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertDoesNotExist()
        badge().assertIsDisplayed()

        TestShots.take("lock-badge")

        holdOnTheStage(CORNER_X, CORNER_Y) { !badgeExists() }
        badge().assertDoesNotExist()
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertExists()
    }

    @Test
    fun theLockButtonLocksAndSaysHowToUnlock() {
        show()
        val howToUnlock = composeTestRule.activity.getString(R.string.gesture_lock_hint)
        val locked = composeTestRule.activity.getString(R.string.gesture_lock_badge)
        TestShots.take("lock-button")

        composeTestRule.onNodeWithTag(GESTURE_LOCK_BUTTON_TAG).assertIsDisplayed().performClick()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertDoesNotExist()
        badge().assertIsDisplayed().assertTextEquals(howToUnlock)
        TestShots.take("lock-hint")

        composeTestRule.mainClock.advanceTimeBy(GESTURE_LOCK_HINT_MS)
        badge().assertTextEquals(locked)
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        badge().assertTextEquals(howToUnlock)

        composeTestRule.mainClock.advanceTimeBy(GESTURE_LOCK_HINT_MS)
        badge().assertTextEquals(locked)
        stage().performTouchInput { click(Offset(width * CORNER_X, height * CORNER_Y)) }
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        badge().assertTextEquals(howToUnlock)

        holdOnTheStage(CORNER_X, CORNER_Y) { !badgeExists() }
        badge().assertDoesNotExist()
    }

    @Test
    fun aTapOrAFourSecondHoldOnTheSwipesButtonChangesNothingAndSaysToHold() {
        show()

        swipesButton().performClick()
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
        swipesWords().assertTextEquals(text(R.string.swipes_switch_hint_off))
        composeTestRule.mainClock.advanceTimeBy(SWIPES_SAID_MS + LONG_PAST_ANY_FADE_MS)
        swipesWords().assertDoesNotExist()
        seekBar().assertExists()

        holdTheSwipesButton(NOT_QUITE_THE_SWIPES_HOLD_MS)
        swipesWords().assertTextEquals(text(R.string.swipes_switch_hint_off))
        assertFalse("a 4-second hold switched the swipes off", swipesOff)
        assertFalse("a 4-second hold on the swipes button engaged the padlock", badgeExists())
        seekBar().assertExists()
    }

    @Test
    fun aFiveSecondHoldSwitchesTheSwipesOffAndAnotherSwitchesThemBackOn() {
        show()

        swipesButton().performTouchInput { down(center) }
        composeTestRule.mainClock.advanceTimeBy(HALF_THE_SWIPES_HOLD_MS)
        swipesWords().assertIsDisplayed().assertTextEquals(text(R.string.swipes_switch_holding_off, 3))
        TestShots.take("swipes-hold")
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_SWIPES_HOLD_MS - HALF_THE_SWIPES_HOLD_MS)
        swipesButton().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
        assertTrue("a 5-second hold did not switch the swipes off", swipesOff)
        assertFalse("the hold on the swipes button engaged the padlock", badgeExists())
        swipesWords().assertTextEquals(text(R.string.swipes_switch_now_off))
        TestShots.take("swipes-off")

        val volumeBefore = musicVolume()
        swipeUpOnTheStage(VOLUME_SIDE_X)
        assertEquals("a swipe up changed the volume while the swipes are off", volumeBefore, musicVolume())
        swipeDownOnTheStage(VOLUME_SIDE_X)
        assertEquals("a swipe down changed the volume while the swipes are off", volumeBefore, musicVolume())
        swipeUpOnTheStage(BRIGHTNESS_SIDE_X)
        assertEquals(
            "a swipe changed the window brightness while the swipes are off",
            ChosenBrightness.FOLLOW_SYSTEM,
            windowBrightness(),
            BRIGHTNESS_EXACT,
        )
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertExists()

        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertDoesNotExist()
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertExists()

        holdTheSwipesButton(PAST_THE_SWIPES_HOLD_MS)
        assertFalse("a second 5-second hold did not bring the swipes back", swipesOff)
        swipesWords().assertTextEquals(text(R.string.swipes_switch_now_on))
        swipeUpOnTheStage(BRIGHTNESS_SIDE_X)
        assertNotEquals(
            "a swipe on the brightness half did nothing after the swipes came back",
            ChosenBrightness.FOLLOW_SYSTEM,
            windowBrightness(),
            BRIGHTNESS_EXACT,
        )
    }

    @Test
    fun slidingOffTheSwipesButtonCancelsAndAThreeSecondHoldOnAnotherControlStillLocks() {
        show()
        val volumeBefore = musicVolume()

        swipesButton().performTouchInput { down(center) }
        composeTestRule.mainClock.advanceTimeBy(PART_OF_A_HOLD_MS)
        swipesButton().performTouchInput { moveBy(Offset(0f, -height * WELL_OFF_THE_BUTTON)) }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
        swipesWords().assertTextEquals(text(R.string.swipes_switch_hint_off))
        swipesButton().performTouchInput { moveBy(Offset(0f, -height * WELL_OFF_THE_BUTTON)) }
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_SWIPES_HOLD_MS)
        swipesButton().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
        assertFalse("a finger that slid off switched the swipes off", swipesOff)
        assertFalse("a finger that slid off the swipes button engaged the padlock", badgeExists())
        assertEquals("sliding off the swipes button changed the volume", volumeBefore, musicVolume())

        seekBar().performTouchInput { down(center) }
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_HOLD_MS)
        composeTestRule.waitUntil(WAIT_FOR_THE_HOLD_MS) { badgeExists() }
        stage().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
        badge().assertIsDisplayed()
    }

    @Test
    fun theControlsStayWhileTheSwipesButtonIsHeldAndHideAfterwards() {
        show()
        composeTestRule.runOnIdle { playing = true }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)

        swipesButton().performTouchInput { down(center) }
        composeTestRule.mainClock.advanceTimeBy(NOT_QUITE_THE_SWIPES_HOLD_MS)
        seekBar().assertExists()
        swipesButton().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(LESS_THAN_THE_AUTOHIDE_MS)
        seekBar().assertExists()

        composeTestRule.mainClock.advanceTimeBy(PAST_THE_AUTOHIDE_MS)
        seekBar().assertDoesNotExist()
    }

    private companion object {
        const val EMPTY_SPOT_X = 0.05f
        const val EMPTY_SPOT_Y = 0.5f
        const val VOLUME_SIDE_X = 0.75f
        const val BRIGHTNESS_SIDE_X = 0.25f
        const val CORNER_X = 0.05f
        const val CORNER_Y = 0.03f
        const val SWIPE_START_Y = 0.7f
        const val SWIPE_TRAVEL = 0.4f
        const val PAST_THE_HOLD_MS = 3_600L
        const val WAIT_FOR_THE_HOLD_MS = 5_000L
        const val LONG_PAST_ANY_FADE_MS = 2_000L
        const val BRIGHTNESS_EXACT = 0.001f
        const val A_FEW_FRAMES_MS = 100L
        const val PART_OF_A_HOLD_MS = 1_000L
        const val HALF_THE_SWIPES_HOLD_MS = 2_500L
        const val NOT_QUITE_THE_SWIPES_HOLD_MS = 4_000L
        const val PAST_THE_SWIPES_HOLD_MS = 5_600L
        const val LESS_THAN_THE_AUTOHIDE_MS = 2_000L
        const val PAST_THE_AUTOHIDE_MS = 4_000L
        const val WELL_OFF_THE_BUTTON = 2f
    }
}
