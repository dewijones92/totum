package com.dewijones92.totum.ui.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.R
import com.dewijones92.totum.common.AudioTrackTag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.moments.Moments
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.Chapter
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.karaoke.SongPart
import com.dewijones92.totum.karaoke.TrackVolumes
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.ScreenTarget
import com.dewijones92.totum.playback.ScreenTargets
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.playback.SubtitleChoice
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlayTrail
import com.dewijones92.totum.queue.TrailNavigation
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.TestShots
import com.dewijones92.totum.ui.cast.LocalScreenControl
import com.dewijones92.totum.ui.cast.SCREEN_BUTTON_TAG
import com.dewijones92.totum.ui.common.LocalMoments
import com.dewijones92.totum.ui.common.MomentsHost
import com.dewijones92.totum.ui.common.PadlockControls
import com.dewijones92.totum.ui.mainThreadScope
import com.dewijones92.totum.video.VideoQuality
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@RunWith(AndroidJUnit4::class)
class FullscreenControlsParityTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private lateinit var player: ExoPlayer

    private var playback by mutableStateOf(initialVideo())
    private var locked by mutableStateOf(false)
    private var swipesOff by mutableStateOf(false)
    private var moreClicks = 0
    private val skipSilenceCalls = mutableListOf<Boolean>()
    private val speedCalls = mutableListOf<Float>()
    private val seekCalls = mutableListOf<SeekAsk>()

    @Before
    fun setUp() {
        ChosenBrightness.forget()
        composeTestRule.runOnUiThread { player = ExoPlayer.Builder(composeTestRule.activity).build() }
    }

    @After
    fun tearDown() {
        composeTestRule.mainClock.autoAdvance = true
        composeTestRule.runOnUiThread {
            composeTestRule.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            player.release()
        }
        ChosenBrightness.forget()
    }

    private val container = FakeAppContainer()
    private val trail = PlayTrail().apply { listOf("one", "two").forEach { noted(playable(it)) } }
    private val trailNavigation = TrailNavigation(trail, container.playbackQueue, mainThreadScope())
    private val moments = MomentsHost(Moments(), save = {}, play = { _, _ -> })
    private val screens = FakePlaybackController().apply {
        screensFlow.value = ScreenTargets(listOf(ScreenTarget("desk", "The desk")))
    }

    private fun playable(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("feed"), "Title of $id", publishedAt = null, duration = null),
        PlayHandle.Podcast(),
    )

    private fun text(id: Int) = composeTestRule.activity.getString(id)

    private fun sheetControl(labelRes: Int) = composeTestRule.onNode(
        hasAnyAncestor(hasTestTag(FULLSCREEN_CONTROLS_SHEET_TAG))
            .and(hasContentDescription(text(labelRes))),
    )

    private fun inSheet(tag: String) = hasAnyAncestor(hasTestTag(FULLSCREEN_CONTROLS_SHEET_TAG)).and(hasTestTag(tag))

    private fun sheetText(label: String) = composeTestRule.onNode(
        hasAnyAncestor(hasTestTag(FULLSCREEN_CONTROLS_SHEET_TAG))
            .and(hasText(label, substring = true)),
    )

    private fun showFullPlayer(
        landscape: Boolean = false,
        withLock: Boolean = true,
        fontScale: Float? = null,
    ) {
        composeTestRule.setContent {
            val baseDensity = LocalDensity.current
            val density = if (fontScale != null) Density(baseDensity.density, fontScale) else baseDensity
            val configuration = Configuration(LocalConfiguration.current).apply {
                if (landscape) orientation = Configuration.ORIENTATION_LANDSCAPE
            }
            CompositionLocalProvider(
                LocalDensity provides density,
                LocalConfiguration provides configuration,
                LocalTrail provides trailNavigation,
                LocalMoments provides moments,
                LocalScreenControl provides screens,
            ) {
                TotumTheme {
                    FullPlayerOverlay(
                        state = playback,
                        player = player,
                        comments = WatchViewModel.CommentsState.Loaded(emptyList()),
                        replies = CommentReplies.None,
                        related = WatchViewModel.RelatedState.Loaded(emptyList()),
                        watchActions = WatchActions.ReadOnly.copy(canAct = true),
                        quality = sampleQuality(),
                        sleepTimer = remember { mutableStateOf(SleepTimerState.Off) },
                        onDismiss = {},
                        onPlayRelated = {},
                        onStartSleep = {},
                        onStopSleepAfterItem = {},
                        onCancelSleep = {},
                        onTogglePlayPause = {},
                        onSeekTo = { seekCalls += it },
                        onSeekBackward = {},
                        onSeekForward = {},
                        onSetSpeed = { next ->
                            speedCalls += next
                            playback = playback.copy(speed = next)
                        },
                        onSetSubtitleLanguage = { code -> playback = playback.copy(subtitleLanguage = code) },
                        onMore = { moreClicks++ },
                        toggles = PlaybackToggles(
                            skipSilence = playback.skipSilence,
                            onSetSkipSilence = { on ->
                                skipSilenceCalls += on
                                playback = playback.copy(skipSilence = on)
                            },
                            onSetVolumeBoost = { boost -> playback = playback.copy(volumeBoost = boost) },
                            onKidLock = {},
                            singer = SingerSwitch(on = true) {},
                            volumes = VolumesControl(
                                TrackVolumes.AS_ON_THE_PAGE,
                                changed = false,
                                parts = SongPart.entries.toSet(),
                                state = null,
                            ),
                        ),
                        queue = QueueControls.None,
                        lock = if (withLock) {
                            GestureLockControls(
                                padlock = PadlockControls(locked, tag = "gesturelock") { locked = !locked },
                                takeTip = { false },
                                swipesOff = swipesOff,
                                toggleSwipes = { swipesOff = !swipesOff },
                            )
                        } else {
                            null
                        },
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun fullscreenControlsSheetExposesPlayerControlsAndTogglesSkipSilence() {
        showFullPlayer()
        composeTestRule.onNodeWithContentDescription(text(R.string.fullscreen_enter)).performClick()
        composeTestRule.waitUntil(WAIT_MS) {
            composeTestRule.onAllNodes(hasTestTag(FULLSCREEN_CONTROLS_BUTTON_TAG))
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_BUTTON_TAG).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_SHEET_TAG).assertIsDisplayed()
        TestShots.take("fullscreen-controls-sheet", withoutToasts = true)

        listOf(
            R.string.playback_speed,
            R.string.skip_silence,
            R.string.volume_boost,
            R.string.audio_track,
            R.string.listen,
            R.string.karaoke_singer,
            R.string.karaoke_volumes,
            R.string.quality,
            R.string.subtitles,
            R.string.sleep_timer,
            R.string.repeat,
            R.string.auto_play_next,
            R.string.sabr_playback,
            R.string.kid_lock,
            R.string.moment_save,
            R.string.like,
            R.string.dislike,
            R.string.watch_later_save,
            R.string.queue_menu,
        ).forEach { labelRes ->
            sheetControl(labelRes).performScrollTo().assertIsDisplayed()
        }
        composeTestRule.onNode(inSheet(TRAIL_BACK_TAG)).performScrollTo().assertIsDisplayed()
        composeTestRule.onNode(inSheet(SCREEN_BUTTON_TAG)).assertIsDisplayed()

        sheetControl(R.string.skip_silence).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue("skip silences did not turn on", playback.skipSilence)
        assertEquals(listOf(true), skipSilenceCalls)
        TestShots.take("fullscreen-skip-silence-on", withoutToasts = true)

        sheetControl(R.string.skip_silence).performClick()
        composeTestRule.waitForIdle()
        assertFalse("skip silences did not turn back off", playback.skipSilence)
        assertEquals(listOf(true, false), skipSilenceCalls)

        sheetControl(R.string.playback_speed).performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("1.5x").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(listOf(1.5f), speedCalls)

        sheetText("Lantern Point").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, seekCalls.size)
        assertEquals(CHAPTER_TWO_MS, seekCalls.single().toMs)
        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_SHEET_TAG).assertDoesNotExist()
    }

    @Test
    fun controlsSheetPausesAutoHideAndBackClosesSheetWithoutLeavingFullscreen() {
        playback = initialVideo().copy(isPlaying = true)
        showFullPlayer(landscape = true)
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_BUTTON_TAG).performClick()
        composeTestRule.mainClock.advanceTimeBy(PAST_AUTOHIDE_MS)
        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_SHEET_TAG).assertIsDisplayed()

        composeTestRule.runOnUiThread { composeTestRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_SHEET_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithContentDescription(text(R.string.fullscreen_exit)).assertIsDisplayed()
    }

    @Test
    fun controlsSheetClosesWhenScreenIsPadlockedAndStaysClosedWhileLocked() {
        showFullPlayer(landscape = true, withLock = true)
        composeTestRule.mainClock.autoAdvance = false

        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_BUTTON_TAG).performClick()
        composeTestRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_SHEET_TAG).assertIsDisplayed()

        composeTestRule.runOnIdle { locked = true }
        composeTestRule.mainClock.advanceTimeBy(SETTLE_MS)
        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_SHEET_TAG).assertDoesNotExist()
        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_BUTTON_TAG).assertDoesNotExist()
    }

    @Test
    fun controlsSheetScrollsCleanlyAtLargeFontScale() {
        showFullPlayer(landscape = true, fontScale = LARGE_FONT_SCALE)

        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_BUTTON_TAG).performClick()
        composeTestRule.waitForIdle()
        TestShots.take("fullscreen-controls-sheet-large-font", withoutToasts = true)
        sheetControl(R.string.queue_menu).performScrollTo().assertIsDisplayed()
        TestShots.take("fullscreen-controls-sheet-large-font-end", withoutToasts = true)

        sheetControl(R.string.queue_menu).performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, moreClicks)
        composeTestRule.onNodeWithTag(FULLSCREEN_CONTROLS_SHEET_TAG).assertDoesNotExist()
    }

    private fun sampleQuality() = QualityControl(
        options = listOf(
            VideoQuality(
                id = "1080",
                label = "1080p",
                height = 1080,
                videoUrl = HttpUrl.of("https://example.test/harbour-1080.mp4"),
                audioUrl = null,
            ),
            VideoQuality(
                id = "720",
                label = "720p",
                height = 720,
                videoUrl = HttpUrl.of("https://example.test/harbour-720.mp4"),
                audioUrl = null,
            ),
        ),
        selectedId = "1080",
        onSelect = {},
        canListen = true,
        audioTracks = listOf(
            AudioTrackTag("en", original = true),
            AudioTrackTag("cy", dubbed = true),
        ),
        audioLanguage = "en",
        onSelectAudioTrack = {},
    )

    private companion object {
        const val WAIT_MS = 5_000L
        const val PAST_AUTOHIDE_MS = 6_000L
        const val SETTLE_MS = 1_000L
        const val LARGE_FONT_SCALE = 1.5f
        const val CHAPTER_TWO_MS = 300_000L

        fun initialVideo() = PlaybackState(
            itemId = MediaItemId("harbour-1"),
            title = "Harbour Lights",
            artist = "North Pier Radio",
            artworkUrl = null,
            kind = MediaKind.VIDEO,
            isPlaying = false,
            positionMs = 45_000,
            durationMs = 1_200_000,
            speed = 1f,
            hasVideo = true,
            skipSilence = false,
            volumeBoost = VolumeBoost.OFF,
            chapters = listOf(
                Chapter(0.seconds, "Opening Tide"),
                Chapter(5.minutes, "Lantern Point"),
            ),
            subtitleChoices = listOf(
                SubtitleChoice("en", "English"),
                SubtitleChoice("cy", "Welsh"),
            ),
        )
    }
}
