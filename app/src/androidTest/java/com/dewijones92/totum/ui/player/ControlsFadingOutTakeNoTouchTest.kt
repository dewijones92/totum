package com.dewijones92.totum.ui.player

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ControlsFadingOutTakeNoTouchTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var player: ExoPlayer
    private val asks = mutableListOf<SeekAsk>()

    private val paused = PlaybackState(
        itemId = MediaItemId("fade"),
        title = "A film",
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
                VideoStageWithControls(
                    state = paused,
                    player = player,
                    settings = VideoSettings.None,
                    fullscreen = false,
                    onToggleFullscreen = {},
                    onDismiss = {},
                    onTogglePlayPause = {},
                    onSeekTo = { asks += it },
                    onSeekBackward = {},
                    onSeekForward = {},
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.mainClock.autoAdvance = false
    }

    private fun seekBar() = composeTestRule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetProgress))

    private fun tapTheVideoAwayFromEveryControl() {
        composeTestRule.onNodeWithTag(VIDEO_STAGE_TAG).performTouchInput {
            click(Offset(width * EMPTY_SPOT_X, height * EMPTY_SPOT_Y))
        }
        composeTestRule.mainClock.advanceTimeByFrame()
    }

    private fun tapTheSeekBarNearItsStart() {
        seekBar().performTouchInput { click(centerLeft.copy(x = width * NEAR_THE_START)) }
    }

    @Test
    fun aTapOnTheSeekBarWhileTheControlsFadeOutDoesNotSeekAndBringsThemBack() {
        show()
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(PART_OF_THE_FADE_MS)
        seekBar().assertExists()

        tapTheSeekBarNearItsStart()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)

        assertEquals("a tap meant to show the controls seeked: ${asks.map { it.toMs }}", 0, asks.size)
        seekBar().assertExists()
    }

    @Test
    fun aSlowPressOnTheSeekBarWhileTheControlsFadeOutBringsThemBackBeforeItLifts() {
        show()
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(PART_OF_THE_FADE_MS)

        seekBar().performTouchInput { down(centerLeft.copy(x = width * NEAR_THE_START)) }
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertExists()

        seekBar().performTouchInput { up() }
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)

        assertEquals("a press meant to show the controls seeked: ${asks.map { it.toMs }}", 0, asks.size)
        seekBar().assertExists()
    }

    @Test
    fun aTapOnTheSeekBarWhileTheControlsFadeInStillSeeks() {
        show()
        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)
        seekBar().assertDoesNotExist()

        tapTheVideoAwayFromEveryControl()
        composeTestRule.mainClock.advanceTimeBy(PART_OF_THE_FADE_MS)
        tapTheSeekBarNearItsStart()
        composeTestRule.mainClock.advanceTimeBy(LONG_PAST_ANY_FADE_MS)

        assertEquals(1, asks.size)
        assertEquals(SeekSource.SEEK_BAR, asks.single().source)
    }

    private companion object {
        const val EMPTY_SPOT_X = 0.05f
        const val EMPTY_SPOT_Y = 0.5f
        const val NEAR_THE_START = 0.1f
        const val PART_OF_THE_FADE_MS = 48L
        const val LONG_PAST_ANY_FADE_MS = 2_000L
    }
}
