package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.ItemFace
import com.dewijones92.totum.domain.ItemShield
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.durations.LengthBackfill
import com.dewijones92.totum.durations.VideoLengths
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.targets.toPlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LocalItemShield
import com.dewijones92.totum.ui.common.LocalLengthBackfill
import com.dewijones92.totum.ui.common.LocalPins
import com.dewijones92.totum.ui.common.MiniPlayerBar
import com.dewijones92.totum.ui.common.PinActions
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.pinnedSection
import com.dewijones92.totum.ui.common.steady
import com.dewijones92.totum.ui.library.DownloadCardHeader
import com.dewijones92.totum.ui.player.UpNextSection
import com.dewijones92.totum.video.LengthCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import java.io.File
import kotlin.time.Duration.Companion.seconds

class CompactThumbnailLengthTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val scope = mainThreadScope()
    private val container = FakeAppContainer()

    @After
    fun stop() = scope.cancel()

    private val hidingShield = object : ItemShield {
        override fun face(item: MediaItem) = ItemFace(
            "🙈 Title hidden",
            item.thumbnailUrl,
            duration = null,
            blurThumbnail = true,
            shielded = true,
        )
    }

    private fun item(id: String, lengthSeconds: Long? = null) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("s"),
        title = "Tennis rally $id",
        publishedAt = null,
        duration = lengthSeconds?.seconds,
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private fun playable(item: MediaItem) = PlayableItem(item, PlayHandle.Video(item.mediaUrl!!))

    private fun backfillAnswering(lengthSeconds: Long): LengthBackfill = LengthBackfill(
        lengths = VideoLengths(
            File(context.cacheDir, "compact-chip-${System.nanoTime()}.json"),
            ask = { LengthCheck.Known(lengthSeconds, wasLive = false, via = "test") },
        ),
        free = { null },
        unmetered = { true },
        onLearned = {},
        scope = scope,
        io = Dispatchers.Main,
    )

    private fun shown(
        shield: ItemShield? = null,
        backfill: LengthBackfill? = null,
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ) = compose.setContent {
        TotumTheme {
            ProvidePlayStates(container, onOpenSource = {}) {
                CompositionLocalProvider(
                    LocalDensity provides Density(LocalDensity.current.density, fontScale),
                    LocalLengthBackfill provides backfill,
                    LocalItemShield provides (shield ?: LocalItemShield.current),
                ) { content() }
            }
        }
    }

    @Test
    fun aDownloadCardsThumbnailSaysTheVideosLength() {
        shown { DownloadCardHeader(item("dl000000001", lengthSeconds = 888)) }

        compose.onNodeWithText("14:48").assertExists()
        TestShots.take("compact-length-downloads-card")
    }

    @Test
    fun aDownloadCardsThumbnailGetsALengthTheBackFillLearns() {
        shown(backfill = backfillAnswering(888)) { DownloadCardHeader(item("dl000000002")) }

        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTextCount("14:48") == 1 }
    }

    @Test
    fun aShieldedDownloadCardHidesTheLengthJustAsARowDoes() {
        shown(shield = hidingShield) { DownloadCardHeader(item("dl000000003", lengthSeconds = 888)) }

        compose.onNodeWithText("14:48").assertDoesNotExist()
    }

    @Test
    fun anUpNextThumbnailSaysTheVideosLength() {
        container.playbackQueue.playAll(
            listOf(
                playable(item("first000001")),
                playable(item("up000000001", 888)),
                playable(item("up000000002", 185))
            ),
        )
        shown { UpNextContent() }

        compose.onNodeWithText("14:48").assertExists()
        compose.onNodeWithText("3:05").assertExists()
        TestShots.take("compact-length-up-next")
    }

    @Test
    fun anUpNextThumbnailGetsALengthTheBackFillLearns() {
        container.playbackQueue.playAll(listOf(playable(item("first000002")), playable(item("up000000003"))))
        shown(backfill = backfillAnswering(888)) { UpNextContent() }

        compose.waitUntil(WAIT_MS) { compose.onAllNodesWithTextCount("14:48") == 1 }
    }

    @Test
    fun aShieldedUpNextRowHidesTheLength() {
        container.playbackQueue.playAll(listOf(playable(item("first000003")), playable(item("up000000004", 888))))
        shown(shield = hidingShield) { UpNextContent() }

        compose.onNodeWithText("14:48").assertDoesNotExist()
    }

    @Test
    fun theMiniPlayersThumbnailSaysTheLengthThePlayerReports() {
        shown { MiniPlayerBar(playing(durationMs = 888_000), onTogglePlayPause = {}, onExpand = {}) }

        compose.onNodeWithText("14:48").assertExists()
        TestShots.take("compact-length-mini-player")
    }

    @Test
    fun inLargeTextTheMiniPlayersThumbnailSaysTheWholeOfAnHour() {
        shown(fontScale = 2f) {
            MiniPlayerBar(playing(durationMs = 3_600_000), onTogglePlayPause = {}, onExpand = {})
        }

        TestShots.take("compact-length-mini-player-large")
        assertWhole("1:00:00")
    }

    @Test
    fun inLargeTextTheOtherSmallThumbnailsSayTheWholeOfALongLength() {
        container.playbackQueue.playAll(
            listOf(playable(item("first000004")), playable(item("up000000005", lengthSeconds = 36_000))),
        )
        shown(fontScale = 2f) {
            Column {
                DownloadCardHeader(item("dl000000004", lengthSeconds = 3_600))
                UpNextContent()
            }
        }

        TestShots.take("compact-length-others-large")
        assertWhole("1:00:00")
        assertWhole("10:00:00")
    }

    private fun assertWhole(length: String) {
        val laidOut = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(length, useUnmergedTree = true).fetchSemanticsNode()
            .config[SemanticsActions.GetTextLayoutResult].action?.invoke(laidOut)
        val text = laidOut.single()
        assertEquals("$length is on one line", length.length, text.getLineEnd(0, visibleEnd = true))
        assertFalse("$length is cut off", text.hasVisualOverflow)
    }

    @Test
    fun aShieldedMiniPlayerHidesTheLength() {
        shown { MiniPlayerBar(playing(888_000).copy(shielded = true), onTogglePlayPause = {}, onExpand = {}) }

        compose.onNodeWithText("14:48").assertDoesNotExist()
    }

    @Test
    fun aLiveMiniPlayerShowsNoLengthChip() {
        shown { MiniPlayerBar(playing(888_000).copy(live = true), onTogglePlayPause = {}, onExpand = {}) }

        compose.onNodeWithText("14:48").assertDoesNotExist()
    }

    @Test
    fun aPinnedVideosThumbnailSaysItsLength() {
        val pin = Pin.Item(backupItem("pin00000001", durationMs = 888_000))
        shown { PinsRow(pin) }

        compose.onNodeWithText("14:48").assertExists()
        TestShots.take("compact-length-pinned-card")
    }

    @Test
    fun aShieldedPinHidesTheLength() {
        val pin = Pin.Item(backupItem("pin00000002", durationMs = 888_000))
        shown(shield = hidingShield) { PinsRow(pin) }

        compose.onNodeWithText("14:48").assertDoesNotExist()
    }

    @Test
    fun theMiniPlayersThumbnailSaysTheLengthTheDeviceReportsWhenPlayingOnATarget() {
        val tv = TargetState(
            Target("lg-tv", "LG TV", TargetKind.TV),
            entries = listOf(TargetEntry(backupItem("tv000000001"))),
            at = 0,
            playing = true,
            positionMs = 1_000,
            durationMs = 888_000,
        )
        val mapped = tv.toPlaybackState(ItemFace("Tennis rally", null, null))!!
        shown { MiniPlayerBar(mapped.steady(), onTogglePlayPause = {}, onExpand = {}) }

        compose.onNodeWithText("14:48").assertExists()
        TestShots.take("compact-length-target-mini-player")
    }

    @Composable
    private fun UpNextContent() {
        val queue by container.playbackQueue.state.collectAsState()
        UpNextSection(upNextControls(container.playbackQueue, queue.upNext))
    }

    @Composable
    private fun PinsRow(pin: Pin) {
        val actions = object : PinActions {
            override val pinned = listOf(pin)
            override fun toggle(pin: Pin) = Unit
            override fun addToHomeScreen(pin: Pin, lockOnOpen: Boolean) = Unit
            override fun play(pin: Pin) = Unit
        }
        CompositionLocalProvider(LocalPins provides actions) { LazyColumn { pinnedSection() } }
    }

    private fun backupItem(id: String, durationMs: Long? = null) = BackupItem(
        id,
        "feed",
        "Tennis rally $id",
        mediaUrl = "https://www.youtube.com/watch?v=$id",
        contentKind = "STANDARD",
        playbackType = "VIDEO",
        handle = "https://www.youtube.com/watch?v=$id",
        durationMs = durationMs,
    )

    private fun playing(durationMs: Long) = PlaybackState(
        itemId = MediaItemId("mini0000001"),
        title = "Tennis rally",
        artist = null,
        artworkUrl = null,
        isPlaying = true,
        positionMs = 1_000,
        durationMs = durationMs,
        speed = 1f,
        hasVideo = true,
    )

    private fun ComposeContentTestRule.onAllNodesWithTextCount(text: String): Int =
        onAllNodesWithText(text).fetchSemanticsNodes().size

    private companion object {
        const val WAIT_MS = 10_000L
    }
}
