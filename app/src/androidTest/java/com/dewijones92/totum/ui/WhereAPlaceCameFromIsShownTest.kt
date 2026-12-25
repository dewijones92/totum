package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.playback.NoOpPlaybackProgressStore
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.ReachedOn
import com.dewijones92.totum.targets.DeviceMark
import com.dewijones92.totum.targets.DeviceMarkState
import com.dewijones92.totum.targets.NotedPlace
import com.dewijones92.totum.targets.OtherPlace
import com.dewijones92.totum.targets.PlaceBook
import com.dewijones92.totum.targets.PlacesFromDevices
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LivePosition
import com.dewijones92.totum.ui.common.LocalDeviceMarks
import com.dewijones92.totum.ui.common.LocalLivePosition
import com.dewijones92.totum.ui.common.LocalOtherPlaces
import com.dewijones92.totum.ui.common.LocalPlayStates
import com.dewijones92.totum.ui.common.LocalReachedOnDevices
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.MessageBar
import com.dewijones92.totum.ui.common.MiniPlayerBar
import com.dewijones92.totum.ui.common.PLAY_GOES_ON_TAG
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.QueueNoticeToasts
import com.dewijones92.totum.ui.common.rememberReachedOnDevices
import com.dewijones92.totum.ui.common.rememberSnackbarOffers
import com.dewijones92.totum.ui.player.ItemFactsCard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class WhereAPlaceCameFromIsShownTest {

    @get:Rule
    val compose = createComposeRule()

    private val container = FakeAppContainer()
    private val soundbar = "🔈 Soundbar"
    private val id = MediaItemId("a")
    private val live = mutableStateOf(LivePosition(REACHED_MS, REACHED_MS))
    private val taken = PlaceBook(
        sentWith = mapOf("a" to NotedPlace(REACHED_MS, LENGTH_MS, from = soundbar, begun = Begun.TOLD)),
        others = mapOf("a" to OtherPlace(PHONE_MS, LENGTH_MS)),
    )
    private val waiting = PlaceBook(
        sentWith = mapOf("a" to NotedPlace(PHONE_MS, LENGTH_MS, begun = Begun.TOLD)),
        others = mapOf("a" to OtherPlace(REACHED_MS, LENGTH_MS, device = soundbar, atMs = 1, waits = true)),
    )

    private fun loaded(atMs: Long, playing: Boolean = false) = PlaybackState(
        itemId = id,
        title = "The long walk home",
        artist = "A Show",
        artworkUrl = null,
        isPlaying = playing,
        wantsToPlay = playing,
        positionMs = atMs,
        durationMs = LENGTH_MS,
        speed = 1f,
    )

    private fun shown(book: PlaceBook, fontScale: Float = 1f, content: @Composable () -> Unit) {
        val places = PlacesFromDevices(NoOpPlaybackProgressStore, { "a" }, load = { book })
        compose.setContent {
            val density = LocalDensity.current.density
            CompositionLocalProvider(LocalDensity provides Density(density, fontScale)) {
                TotumTheme {
                    ProvidePlayStates(container, onOpenSource = {}) {
                        CompositionLocalProvider(
                            LocalOtherPlaces provides places,
                            LocalReachedOnDevices provides rememberReachedOnDevices(places),
                            LocalLivePosition provides live,
                            content = content,
                        )
                    }
                }
            }
        }
    }

    private fun message(fontScale: Float, back: (QueueNotice.CarriedOn) -> Unit = {}) {
        shown(taken, fontScale) {
            val host = remember { SnackbarHostState() }
            CompositionLocalProvider(LocalSnackbarOffers provides rememberSnackbarOffers(host)) {
                QueueNoticeToasts(container.playbackQueue, back)
                Scaffold(Modifier.fillMaxSize(), snackbarHost = { MessageBar(host) }) { room ->
                    Column(Modifier.padding(room)) {}
                }
            }
        }
        compose.waitForIdle()
        container.playbackQueue.announce(notice)
        compose.waitUntil(WAIT_MS) {
            compose.onAllNodes(hasText(MESSAGE)).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private val notice = QueueNotice.CarriedOn(REACHED_MS, ReachedOn("a", soundbar, insteadMs = PHONE_MS))

    @Test
    fun theMessageNamesTheSpeakerAndItsButtonGoesBack() {
        val asked = mutableListOf<QueueNotice.CarriedOn>()
        message(fontScale = 1f) { asked += it }

        compose.onNodeWithText(MESSAGE).assertIsDisplayed()
        TestShots.take("place-message")
        compose.onNodeWithText("↩️ 12:00 instead").assertIsDisplayed().performClick()
        compose.waitForIdle()

        assertEquals(listOf(notice), asked)
    }

    @Test
    fun theMessageAndItsButtonAreWholeInLargeText() {
        message(fontScale = 2f)
        compose.waitForIdle()
        TestShots.take("place-message-large")

        val words = compose.onNodeWithText(MESSAGE).assertIsDisplayed()
        val button = compose.onNodeWithText("↩️ 12:00 instead").assertIsDisplayed()
        val laidOut = mutableListOf<TextLayoutResult>()
        words.fetchSemanticsNode().config[SemanticsActions.GetTextLayoutResult].action?.invoke(laidOut)
        assertFalse("the end of the message is cut off", laidOut.single().hasVisualOverflow)
        assertTrue(
            "the button is under the message, not beside it",
            button.getUnclippedBoundsInRoot().top >= words.getUnclippedBoundsInRoot().bottom,
        )
    }

    private fun page(fontScale: Float) = shown(taken, fontScale) {
        Column(Modifier.fillMaxWidth()) { ItemFactsCard(loaded(REACHED_MS), onSeekTo = {}) }
    }

    @Test
    fun theItemPageSaysWhereThePlaceCameFromUntilThePhonePlaysOn() {
        page(fontScale = 1f)

        compose.onNodeWithText("40:12, reached on 🔈 Soundbar").assertIsDisplayed()
        compose.onNodeWithText("12:00 on 📱 this phone. Tap to go there").assertIsDisplayed()
        TestShots.take("place-item-page")

        compose.runOnIdle { live.value = LivePosition(REACHED_MS + 60_000, REACHED_MS + 60_000) }
        compose.onNodeWithText("40:12, reached on 🔈 Soundbar").assertDoesNotExist()
    }

    @Test
    fun theItemPageIsWholeInLargeText() {
        page(fontScale = 2f)

        compose.onNodeWithText("40:12, reached on 🔈 Soundbar").assertIsDisplayed()
        TestShots.take("place-item-page-large")
    }

    private fun pausedPlayer(book: PlaceBook, fontScale: Float = 1f, playing: Boolean = false) {
        live.value = LivePosition(PHONE_MS, PHONE_MS)
        shown(book, fontScale) { MiniPlayerBar(loaded(PHONE_MS, playing), onTogglePlayPause = {}, onExpand = {}) }
        compose.waitForIdle()
    }

    @Test
    fun thePausedPlayerSaysWherePlayWillGoOn() {
        pausedPlayer(waiting)

        compose.onNodeWithText(PLAY_GOES_ON, useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("place-paused-player")
    }

    @Test
    fun thePausedPlayerIsWholeInLargeText() {
        pausedPlayer(waiting, fontScale = 2f)

        compose.onNodeWithText(PLAY_GOES_ON, useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("place-paused-player-large")
    }

    @Test
    fun aPlaceFurtherBackIsNotPromisedByThePausedPlayer() {
        val behind = OtherPlace(60_000, LENGTH_MS, device = soundbar, atMs = 1, waits = true)
        pausedPlayer(waiting.copy(others = mapOf("a" to behind)))

        compose.onNodeWithTag(PLAY_GOES_ON_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun aPlayingPlayerPromisesNothing() {
        pausedPlayer(waiting, playing = true)

        compose.onNodeWithTag(PLAY_GOES_ON_TAG, useUnmergedTree = true).assertDoesNotExist()
    }

    private val savedAt = mutableStateOf<Map<MediaItemId, PlayState>>(
        mapOf(id to PlayState.InProgress(REACHED_MS, LENGTH_MS)),
    )

    private fun row(fontScale: Float) = shown(taken, fontScale) {
        val item = MediaItem(id, SourceId("s"), "The long walk home", publishedAt = null, duration = null)
        val mark = DeviceMark("bar", soundbar, 0xFF7B3FE4L, DeviceMarkState.PLAYED)
        CompositionLocalProvider(
            LocalPlayStates provides savedAt,
            LocalDeviceMarks provides remember { mutableStateOf(mapOf("a" to mark)) },
        ) {
            MediaItemRow(item = item, subtitleLines = listOf("A Show"), pillar = MediaKind.PODCAST, onPlay = {})
        }
    }

    @Test
    fun aRowSaysItsPlaceIsFromTheSpeakerUntilThePhonePlaysOn() {
        row(fontScale = 1f)

        compose.onNodeWithText("🔈 Reached 40:12 on Soundbar", useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("place-row")

        compose.runOnIdle { savedAt.value = mapOf(id to PlayState.InProgress(REACHED_MS + 60_000, LENGTH_MS)) }
        compose.onNodeWithText("🔈 Played on Soundbar", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun aRowIsWholeInLargeText() {
        row(fontScale = 2f)

        compose.onNodeWithText("🔈 Reached 40:12 on Soundbar", useUnmergedTree = true).assertIsDisplayed()
        TestShots.take("place-row-large")
    }

    private companion object {
        const val REACHED_MS = 2_412_000L
        const val PHONE_MS = 720_000L
        const val LENGTH_MS = 3_600_000L
        const val WAIT_MS = 5_000L
        const val MESSAGE = "▶️ Carried on from 40:12, reached on 🔈 Soundbar"
        const val PLAY_GOES_ON = "▶️ Play goes on from 40:12, reached on 🔈 Soundbar"
    }
}
