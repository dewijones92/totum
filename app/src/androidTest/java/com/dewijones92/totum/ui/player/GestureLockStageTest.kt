package com.dewijones92.totum.ui.player

import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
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
import com.dewijones92.totum.ui.common.LOCKED_SHEET_TAG
import com.dewijones92.totum.ui.common.PadlockControls
import com.dewijones92.totum.ui.common.UNLOCK_ICON_TAG
import com.dewijones92.totum.ui.common.UNLOCK_STAYS_MS
import com.dewijones92.totum.ui.common.UNLOCK_WORDS_TAG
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
    private var locked by mutableStateOf(false)

    private val paused = PlaybackState(
        itemId = MediaItemId("padlock"),
        title = "A very long title for a film that runs well past the middle of the stage, " +
            "so words drawn across it could not be missed",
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
                        padlock = PadlockControls(locked, tag = \"gesturelock\") { locked = !locked },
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

    private fun icon() = composeTestRule.onNodeWithTag(UNLOCK_ICON_TAG)

    private fun words() = composeTestRule.onNodeWithTag(UNLOCK_WORDS_TAG, useUnmergedTree = true)

    private fun nothingIsOverThePicture() {
        icon().assertDoesNotExist()
        words().assertDoesNotExist()
        seekBar().assertDoesNotExist()
    }

    private fun leaveItAloneUntilTheIconIsGone() {
        composeTestRule.mainClock.advanceTimeBy(UNLOCK_STAYS_MS + LONG_PAST_ANY_FADE_MS)
        nothingIsOverThePicture()
    }

    private fun holdTheIcon(forMs: Long) {
        icon().performTouchInput { down(center) }
        composeTestRule.mainClock.advanceTimeBy(forMs)
        if (locked) icon().performTouchInput { up() } else stage().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
    }

    private fun stage() = composeTestRule.onNodeWithTag(VIDEO_STAGE_TAG)

    private fun tapTheVideoAwayFromEveryControl() {
        stage().performTouchInput { click(Offset(width * EMPTY_SPOT_X, height * EMPTY_SPOT_Y)) }
        composeTestRule.mainClock.advanceTimeByFrame()
    }

    private fun holdOnTheStage(x: Float, y: Float) {
        stage().performTouchInput { down(Offset(width * x, height * y)) }
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_HOLD_MS)
        stage().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeByFrame()
    }

    private fun restAHandOnThePicture() = stage().performTouchInput {
        down(0, Offset(width * EMPTY_SPOT_X, height * EMPTY_SPOT_Y))
        down(1, Offset(width * EMPTY_SPOT_X, height * BESIDE_THE_EMPTY_SPOT_Y))
    }

    private fun holdTheIconWithAnotherFinger() {
        val middle = icon().fetchSemanticsNode().boundsInRoot.center
        val onTheStage = middle - stage().fetchSemanticsNode().boundsInRoot.topLeft
        stage().performTouchInput { down(2, onTheStage) }
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_HOLD_MS)
        stage().performTouchInput { up(2) }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
    }

    private fun liftTheHand() {
        stage().performTouchInput {
            up(0)
            up(1)
        }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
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
    fun aHoldLocksTheScreenAndAHoldOnTheIconUnlocksIt() {
        show()
        seekBar().assertExists()

        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertDoesNotExist()
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertExists()

        holdOnTheStage(EMPTY_SPOT_X, EMPTY_SPOT_Y)
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        assertTrue("a 3-second hold on the picture did not lock", locked)
        icon().assertIsDisplayed()
        seekBar().assertDoesNotExist()

        val volumeBefore = musicVolume()
        swipeUpOnTheStage(VOLUME_SIDE_X)
        assertEquals("a swipe on the volume half changed the volume while locked", volumeBefore, musicVolume())
        swipeUpOnTheStage(BRIGHTNESS_SIDE_X)
        assertEquals(
            "a swipe on the brightness half claimed the window brightness while locked",
            ChosenBrightness.FOLLOW_SYSTEM,
            windowBrightness(),
            BRIGHTNESS_EXACT,
        )
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertDoesNotExist()

        holdTheIcon(PAST_THE_HOLD_MS)
        assertFalse("a 3-second hold on the icon did not unlock", locked)
        icon().assertDoesNotExist()
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertExists()
    }

    @Test
    fun atRestNothingIsOverThePictureAndATouchBringsTheIconWhereThePadlockWas() {
        show()
        val padlock = composeTestRule.onNodeWithTag(GESTURE_LOCK_BUTTON_TAG).assertIsDisplayed()
        val padlockAt = padlock.fetchSemanticsNode().boundsInRoot
        TestShots.take("lock-button")

        padlock.performClick()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        icon().assertIsDisplayed()
        words().assertIsDisplayed().assertTextEquals(text(R.string.unlock_hint))
        val iconAt = icon().fetchSemanticsNode().boundsInRoot
        assertTrue("the icon at $iconAt is not over the padlock at $padlockAt", iconAt.contains(padlockAt.center))

        leaveItAloneUntilTheIconIsGone()
        TestShots.take("lock-at-rest", withoutToasts = true)

        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        icon().assertIsDisplayed()
        words().assertTextEquals(text(R.string.unlock_hint))
        TestShots.take("lock-icon", withoutToasts = true)
        leaveItAloneUntilTheIconIsGone()
        assertTrue(locked)
    }

    @Test
    fun aTapOrATwoSecondHoldOnTheIconDoesNotUnlockAndSaysToKeepHolding() {
        locked = true
        show()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)

        icon().performClick()
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
        assertTrue("a tap on the icon unlocked", locked)
        words().assertTextEquals(text(R.string.unlock_keep_holding))

        icon().performTouchInput { down(center) }
        composeTestRule.mainClock.advanceTimeBy(HALF_THE_UNLOCK_HOLD_MS)
        words().assertTextEquals(text(R.string.unlock_holding, 2))
        TestShots.take("lock-hold", withoutToasts = true)
        icon().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_HOLD_MS)
        assertTrue("a short hold on the icon unlocked", locked)
        words().assertTextEquals(text(R.string.unlock_keep_holding))

        leaveItAloneUntilTheIconIsGone()
        assertTrue(locked)
    }

    @Test
    fun aHoldThatBeginsWithTheTouchThatShowedTheIconDoesNotUnlockAndNeitherDoesTheOldCorner() {
        locked = true
        show()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        val middle = icon().fetchSemanticsNode().boundsInRoot.center
        val onTheStage = middle - stage().fetchSemanticsNode().boundsInRoot.topLeft
        leaveItAloneUntilTheIconIsGone()

        stage().performTouchInput { down(onTheStage) }
        composeTestRule.mainClock.advanceTimeBy(UNLOCK_STAYS_MS + PAST_THE_HOLD_MS)
        assertTrue("the touch that brought the icon up unlocked", locked)
        icon().assertIsDisplayed()
        stage().performTouchInput { up() }
        leaveItAloneUntilTheIconIsGone()

        holdOnTheStage(CORNER_X, CORNER_Y)
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_HOLD_MS)
        assertTrue("the unmarked corner still unlocks", locked)
    }

    @Test
    fun aHandThatRestsOnThePictureDoesNotKeepAnotherFingerFromUnlocking() {
        locked = true
        show()
        leaveItAloneUntilTheIconIsGone()

        restAHandOnThePicture()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        stage().performTouchInput { up(0) }
        composeTestRule.mainClock.advanceTimeBy(UNLOCK_STAYS_MS + LONG_PAST_ANY_FADE_MS)
        icon().assertIsDisplayed()
        holdTheIconWithAnotherFinger()
        assertFalse("a resting hand kept another finger from unlocking", locked)
        stage().performTouchInput { up(1) }
    }

    @Test
    fun theHandThatLockedThePictureMayRestThereWhileAnotherFingerUnlocks() {
        show()
        restAHandOnThePicture()
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_HOLD_MS)
        assertTrue("a resting hand did not lock", locked)
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)

        holdTheIconWithAnotherFinger()
        assertFalse("the hand that locked kept another finger from unlocking", locked)
        liftTheHand()
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_HOLD_MS)
        assertFalse("lifting the hand locked again", locked)
    }

    @Test
    fun aLockKeptFromBeforeTheUpdateShowsTheIconAtOnceAndBackIsStillIgnored() {
        locked = true
        show()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)

        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
        assertTrue("back unlocked", locked)
        assertFalse("back left the locked screen", composeTestRule.activity.isFinishing)

        holdTheIcon(PAST_THE_HOLD_MS)
        assertFalse("the icon of a lock kept from before did not unlock", locked)
    }

    @Test
    fun withAScreenReaderTheIconHasANameAndUnlocksWithoutAHold() {
        locked = true
        show()
        leaveItAloneUntilTheIconIsGone()

        composeTestRule.onNodeWithTag(LOCKED_SHEET_TAG)
            .assertContentDescriptionEquals(text(R.string.gesture_lock_sheet))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        assertTrue("asking for the controls unlocked", locked)

        icon()
            .assertContentDescriptionEquals(text(R.string.unlock_icon))
            .performSemanticsAction(SemanticsActions.OnClick)
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
        assertFalse("the icon's action did not unlock", locked)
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
        assertFalse("a 4-second hold on the swipes button engaged the padlock", locked)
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
        assertFalse("the hold on the swipes button engaged the padlock", locked)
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
        assertFalse("a finger that slid off the swipes button engaged the padlock", locked)
        assertEquals("sliding off the swipes button changed the volume", volumeBefore, musicVolume())

        seekBar().performTouchInput { down(center) }
        composeTestRule.mainClock.advanceTimeBy(PAST_THE_HOLD_MS)
        stage().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(A_FEW_FRAMES_MS)
        assertTrue("a 3-second hold on the seek bar did not lock", locked)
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
        const val BESIDE_THE_EMPTY_SPOT_Y = 0.6f
        const val VOLUME_SIDE_X = 0.75f
        const val BRIGHTNESS_SIDE_X = 0.25f
        const val CORNER_X = 0.05f
        const val CORNER_Y = 0.03f
        const val SWIPE_START_Y = 0.7f
        const val SWIPE_TRAVEL = 0.4f
        const val PAST_THE_HOLD_MS = 3_600L
        const val HALF_THE_UNLOCK_HOLD_MS = 1_500L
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
