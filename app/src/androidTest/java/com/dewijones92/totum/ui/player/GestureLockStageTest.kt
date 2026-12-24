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
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GestureLockStageTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var player: ExoPlayer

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
    }

    private fun show() {
        composeTestRule.setContent {
            TotumTheme {
                var locked by remember { mutableStateOf(false) }
                VideoStageWithControls(
                    state = paused,
                    player = player,
                    settings = VideoSettings.None,
                    fullscreen = true,
                    onToggleFullscreen = {},
                    onDismiss = {},
                    onTogglePlayPause = {},
                    onSeekTo = {},
                    onSeekBackward = {},
                    onSeekForward = {},
                    lock = GestureLockControls(locked, toggle = { locked = !locked }, takeTip = { false }),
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

    private fun swipeUpOnTheStage(x: Float) {
        stage().performTouchInput {
            down(Offset(width * x, height * SWIPE_START_Y))
            moveBy(Offset(0f, -height * SWIPE_TRAVEL))
            up()
        }
        composeTestRule.mainClock.advanceTimeByFrame()
    }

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
    }
}
