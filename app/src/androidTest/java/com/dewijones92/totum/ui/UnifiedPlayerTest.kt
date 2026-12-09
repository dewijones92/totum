package com.dewijones92.totum.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SleepTimerState
import com.dewijones92.totum.playback.VolumeBoost
import com.dewijones92.totum.targets.toPlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LocalQueueSkip
import com.dewijones92.totum.ui.common.QueueSkip
import com.dewijones92.totum.ui.common.steady
import com.dewijones92.totum.ui.player.CommentReplies
import com.dewijones92.totum.ui.player.FullPlayerOverlay
import com.dewijones92.totum.ui.player.LocalPlayerDestination
import com.dewijones92.totum.ui.player.PlaybackToggles
import com.dewijones92.totum.ui.player.PlayerActions
import com.dewijones92.totum.ui.player.PlayerDestination
import com.dewijones92.totum.ui.player.PlayerDestinationTheme
import com.dewijones92.totum.ui.player.QualityControl
import com.dewijones92.totum.ui.player.WatchActions
import com.dewijones92.totum.ui.player.WatchViewModel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.time.Duration

@RunWith(AndroidJUnit4::class)
class UnifiedPlayerTest {

    @get:Rule
    val compose = createComposeRule()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private class Recording : PlayerActions {
        val calls = CopyOnWriteArrayList<String>()
        override fun togglePlayPause() { calls += "toggle" }
        override fun seekTo(positionMs: Long) { calls += "seekTo" }
        override fun seekBackward() { calls += "back" }
        override fun seekForward() { calls += "forward" }
        override fun skipPrevious() { calls += "previous" }
        override fun skipNext() { calls += "next" }
        override fun setSpeed(speed: Float) { calls += "speed" }
        override fun setSubtitleLanguage(languageCode: String?) { calls += "subtitles" }
        override fun setSkipSilence(enabled: Boolean) { calls += "silence" }
        override fun setVolumeBoost(boost: VolumeBoost) { calls += "boost" }
        override fun setRepeatMode(mode: RepeatMode) { calls += "repeat" }
        override fun startSleep(duration: Duration) { calls += "sleep" }
        override fun stopSleepAfterItem() { calls += "sleepItem" }
        override fun cancelSleep() { calls += "sleepCancel" }
    }

    private val film = BackupItem(
        "film-1",
        "feed",
        "Toy Story",
        thumbnailUrl = null,
        mediaUrl = "https://example.com/film.mp4",
        contentKind = "STANDARD",
        playbackType = "VIDEO",
        handle = "https://www.youtube.com/watch?v=aaaaaaaaaaa",
        durationMs = 4_860_000,
    )
    private val tv = TargetState(
        Target("lg", "LG TV", TargetKind.TV),
        listOf(TargetEntry(film)),
        at = 0,
        playing = true,
        positionMs = 125_000,
        durationMs = 4_860_000,
    )
    private val face = ItemFace("Toy Story", HttpUrl.of("https://example.com/film.jpg"), null)

    private val phone = PlaybackState(
        itemId = MediaItemId("film-1"),
        title = "Toy Story",
        artist = "Pixar",
        artworkUrl = null,
        speed = 1f,
        kind = MediaKind.VIDEO,
        isPlaying = true,
        positionMs = 125_000,
        durationMs = 4_860_000,
    )

    private class Shown(val state: PlaybackState, val actions: PlayerActions, val destination: PlayerDestination?)

    private val shown = mutableStateOf(Shown(phone, Recording(), null))

    private fun show(state: PlaybackState, actions: PlayerActions, destination: PlayerDestination?) {
        shown.value = Shown(state, actions, destination)
        compose.waitForIdle()
    }

    private fun start() {
        compose.setContent {
            val current = shown.value
            val destination = current.destination
            TotumTheme {
                val skip =
                    remember(current.actions) { QueueSkip(current.actions::skipPrevious, current.actions::skipNext) }
                androidx.compose.runtime.CompositionLocalProvider(
                    LocalPlayerDestination provides destination,
                    LocalQueueSkip provides skip,
                ) {
                    PlayerDestinationTheme(destination) {
                        FullPlayerOverlay(
                            state = current.state.steady(),
                            player = null,
                            comments = WatchViewModel.CommentsState.Loaded(emptyList()),
                            replies = CommentReplies.None,
                            related = WatchViewModel.RelatedState.Loaded(emptyList()),
                            watchActions = WatchActions.ReadOnly,
                            quality = QualityControl.None,
                            sleepTimer = remember { mutableStateOf(SleepTimerState.Off) },
                            onDismiss = {},
                            onPlayRelated = {},
                            actions = current.actions,
                            onMore = null,
                            toggles = PlaybackToggles(),
                        )
                    }
                }
            }
        }
    }

    private val controls = listOf(R.string.pause, R.string.seek_back, R.string.seek_forward, R.string.skip_to_next)

    private fun present(res: Int) =
        compose.onAllNodesWithContentDescription(context.getString(res)).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun thePlayerOffersTheSameControlsForThePhoneAndForADevice() {
        start()
        val onPhone = controls.filter { present(it) }

        val destination = PlayerDestination("lg", "LG TV", "📺", TargetKind.TV, Color.Blue)
        show(tv.toPlaybackState(face)!!, Recording(), destination)
        val onDevice = controls.filter { present(it) }

        assertEquals("the device's player has the phone's control set", onPhone, onDevice)
        assertEquals("the phone's player offers every control checked", controls, onPhone)
    }

    private fun bufferLinePresent(): Boolean =
        compose.onAllNodesWithText(context.getString(R.string.buffer_ahead, 0), substring = true)
            .fetchSemanticsNodes().isNotEmpty()

    private fun bufferLineAppearsWithin(ms: Long): Boolean =
        runCatching { compose.waitUntil(ms) { bufferLinePresent() } }.isSuccess

    @Test
    fun thePhonesPlayerSaysHowFarAheadItHasBuffered() {
        start()

        assertEquals(true, bufferLineAppearsWithin(BUFFER_LINE_WAIT_MS))
    }

    @Test
    fun aDevicesPlayerNeverShowsThePhonesBufferLine() {
        shown.value = Shown(
            tv.toPlaybackState(face)!!,
            Recording(),
            PlayerDestination("lg", "LG TV", "📺", TargetKind.TV, Color.Blue),
        )
        start()

        assertEquals("a device has no phone buffer to report", false, bufferLineAppearsWithin(BUFFER_LINE_WAIT_MS))
    }

    @Test
    fun eachControlOnADevicesPlayerReachesTheDevicesActionsAndNothingElse() {
        start()
        val actions = Recording()
        show(tv.toPlaybackState(face)!!, actions, PlayerDestination("lg", "LG TV", "📺", TargetKind.TV, Color.Blue))

        controls.forEach { res -> compose.onNodeWithContentDescription(context.getString(res)).performClick() }

        assertEquals(listOf("toggle", "back", "forward", "next"), actions.calls.toList())
    }

    private companion object {
        const val BUFFER_LINE_WAIT_MS = 6_000L
    }
}
