package com.dewijones92.totum.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onChildren
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.pins.Pin
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.KeptTally
import com.dewijones92.totum.ui.common.LocalDownloadStates
import com.dewijones92.totum.ui.common.LocalPiKnowledge
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.PinChoiceRow
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.pinCardTag
import com.dewijones92.totum.ui.common.pinChoiceTag
import com.dewijones92.totum.ui.common.pinnedSection
import com.dewijones92.totum.ui.music.PlaylistRow
import com.dewijones92.totum.ui.player.ITEM_FACTS_TAG
import com.dewijones92.totum.ui.player.ItemFactsCard
import com.dewijones92.totum.ui.player.UpNextSection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class KeptSideBySideTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val container = FakeAppContainer()

    private val film = MediaItem(
        id = MediaItemId("jellyfin:00112233445566778899aabbccddeeff"),
        sourceId = SourceId("jellyfin:films"),
        title = "The Clockmaker's Garden",
        publishedAt = null,
        duration = null,
        publishedText = "1968",
        mediaUrl = HttpUrl.of("https://films.test/garden.mkv"),
    ).asPlayable()

    private val unsaved = video("unsaved0001", "How a canal lock works")
    private val saved = video("saved000001", "Knots worth knowing")
    private val album = Pin.Album("MPREb_side", "Guitar Recital", null)
    private val pins = listOf(Pin.of(film), Pin.of(unsaved), Pin.of(saved), album)

    private val downloads = mutableStateOf<Map<MediaItemId, DownloadState>>(
        mapOf(saved.item.id to DownloadState.Downloaded("/saved.mp4", height = 720)),
    )
    private val pi = mutableStateOf<PiKnowledge>(PiKnowledge.Heard(emptyMap(), fromDisk = false))

    private fun video(id: String, title: String): PlayableItem {
        val url = HttpUrl.of("https://www.youtube.com/watch?v=$id")
        val item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("yt"),
            title = title,
            publishedAt = null,
            duration = null,
            author = "The Tool Shed",
            mediaUrl = url,
        )
        return PlayableItem(item, PlayHandle.Video(url))
    }

    private fun shown(
        dark: Boolean = false,
        zoom: Float = CARDS_FIT,
        fontScale: Float = 1f,
        content: @Composable () -> Unit,
    ) = compose.setContent {
        val density = LocalDensity.current.density
        CompositionLocalProvider(LocalDensity provides Density(density * zoom, fontScale)) {
            TotumTheme(darkTheme = dark) {
                ProvidePlayStates(container, onOpenSource = {}) {
                    CompositionLocalProvider(LocalDownloadStates provides downloads, LocalPiKnowledge provides pi) {
                        Surface(Modifier.fillMaxSize()) { content() }
                    }
                }
            }
        }
    }

    private fun showPins(dark: Boolean = false, zoom: Float = CARDS_FIT, fontScale: Float = 1f) {
        pins.asReversed().forEach(container.pinStore::pin)
        shown(dark, zoom, fontScale) { LazyColumn { pinnedSection() } }
        compose.waitForNode(hasText(words(R.string.kept_no_songs_here)), WAIT_MS)
    }

    private fun words(resource: Int) = context.getString(resource)

    private fun eachSaysWhere(tag: (String) -> String) {
        fun says(pin: Pin, what: SemanticsMatcher) = compose.onNodeWithTag(tag(pin.key)).assert(what)
        says(pins[0], hasText("🏠 Only on the Pi · Video"))
        says(pins[0], hasText("📅 1968"))
        says(pins[1], hasText(words(R.string.kept_not_saved)))
        says(pins[2], hasText("📱 On this phone · Video · 720p"))
        says(pins[3], hasText(words(R.string.kept_no_songs_here)))
    }

    @Test
    fun aFilmOnThePiAnUnsavedVideoASavedOneAndAnAlbumEachSayWhereTheyAreKept() {
        showPins()

        eachSaysWhere(::pinCardTag)
        compose.runOnIdle {
            val told = KeptTally.shared.diagnostics()["kept.card"].orEmpty()
            assertTrue(told, "pi=" in told && "not saved=" in told && "none here=" in told)
        }
        TestShots.take("kept-cards-light")
    }

    @Test
    fun theyReadTheSameInTheDark() {
        showPins(dark = true)

        eachSaysWhere(::pinCardTag)
        TestShots.take("kept-cards-dark")
    }

    @Test
    fun theyReadTheSameInLargeLetters() {
        showPins(zoom = LARGE_CARDS_FIT, fontScale = 2f)

        eachSaysWhere(::pinCardTag)
        TestShots.take("kept-cards-large-letters")
    }

    @Test
    fun aPiThatHasNotAnsweredIsNeverANo() {
        pi.value = PiKnowledge.NotHeard
        showPins()

        compose.onNodeWithTag(pinCardTag(pins[1].key)).assert(hasText(words(R.string.kept_not_known)))
        compose.onAllNodesWithText(words(R.string.kept_not_saved)).assertCountEquals(0)
        TestShots.take("kept-cards-pi-not-heard")
    }

    @Test
    fun aPickerSaysWhatTheCardsSay() {
        shown { Column { pins.forEach { pin -> PinChoiceRow(pin, selected = pin == album) {} } } }
        compose.waitForNode(hasText(words(R.string.kept_no_songs_here)), WAIT_MS)

        eachSaysWhere(::pinChoiceTag)
        TestShots.take("kept-picker")
    }

    @Test
    fun upNextAndAPlaylistSayItToo() {
        container.playbackQueue.playAll(listOf(saved, unsaved, film))
        shown(zoom = 1f) {
            Column {
                val queue by container.playbackQueue.state.collectAsState()
                UpNextSection(upNextControls(container.playbackQueue, queue.upNext))
                PlaylistRow("Songs for a walk", "12 songs", null, onOpen = {}, browseId = "PLside")
            }
        }
        compose.waitForNode(hasText(words(R.string.kept_cannot_tell)), WAIT_MS)

        compose.onAllNodesWithText(words(R.string.kept_not_saved), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodesWithText("🏠 Only on the Pi · Video", useUnmergedTree = true).assertCountEquals(1)
        TestShots.take("kept-up-next-and-playlist")
    }

    @Test
    fun anUpNextRowSaysItsGroupAndWhereItIsKeptInLargeLetters() {
        val group = QueueGroup("album:side", "Songs for a walk")
        container.playbackQueue.playAll(listOf(saved, unsaved, film), group)
        shown(zoom = 1f, fontScale = 2f) {
            val queue by container.playbackQueue.state.collectAsState()
            UpNextSection(upNextControls(container.playbackQueue, queue.upNext))
        }
        compose.waitForNode(hasText(unsaved.item.title), WAIT_MS)
        TestShots.take("kept-up-next-group-large-letters")

        compose.typeInListFilter("canal") { compose.waitForIdle() }

        compose.onNodeWithText(unsaved.item.title)
            .assert(hasText(context.getString(R.string.queue_row_in_group, group.title)))
            .assert(hasText(words(R.string.kept_not_saved)))
        TestShots.take("kept-up-next-both-lines-large-letters")
    }

    @Test
    fun aFeedOfUnsavedVideosIsNoTallerForSayingSo() {
        val feed = List(FEED_ROWS) { video("feed%07d".format(it), FEED_TITLES[it % FEED_TITLES.size]) }
        pi.value = PiKnowledge.Asking
        shown(zoom = 1f) {
            LazyColumn(Modifier.testTag(FEED_TAG)) {
                items(feed, key = { it.item.id.value }) { row ->
                    MediaItemRow(
                        item = row.item,
                        subtitleLines = listOf("👤 The Tool Shed", "👁️ 12K views", "📅 3 days ago"),
                        pillar = MediaKind.VIDEO,
                        onPlay = {},
                    )
                }
            }
        }
        fun heights() = compose.onNodeWithTag(FEED_TAG).onChildren().fetchSemanticsNodes().map { it.size.height }
        fun said() = compose.onAllNodesWithText(words(R.string.kept_not_saved), useUnmergedTree = true)

        said().assertCountEquals(0)
        val before = heights()
        TestShots.take("kept-feed-before")

        compose.runOnIdle { pi.value = PiKnowledge.Heard(emptyMap(), fromDisk = false) }
        compose.waitForIdle()

        assertTrue("every row in view says it", said().fetchSemanticsNodes().size >= before.size)
        assertEquals("the same rows, each as tall as before", before, heights())
        TestShots.take("kept-feed-now")
    }

    @Test
    fun theItemPageSaysItUnderAboutThis() {
        val playing = listOf(film, unsaved, saved).map {
            PlaybackState(
                itemId = it.item.id,
                title = it.item.title,
                artist = it.item.author,
                artworkUrl = null,
                isPlaying = false,
                positionMs = 0,
                durationMs = LENGTH_MS,
                speed = 1f,
            )
        }
        shown { Column { playing.forEach { ItemFactsCard(it) } } }

        fun card(index: Int) = compose.onAllNodesWithTag(ITEM_FACTS_TAG)[index]
        card(0).assert(hasAnyDescendant(hasText("🏠 Only on the Pi")))
        card(1).assert(hasAnyDescendant(hasText(words(R.string.item_fact_kept))))
        card(1).assert(hasAnyDescendant(hasText(words(R.string.kept_not_saved))))
        card(2).assert(hasAnyDescendant(hasText("Video · 720p · plays offline")))
        TestShots.take("kept-item-page")
    }

    private companion object {
        const val LENGTH_MS = 600_000L
        const val FEED_TAG = "kept-feed"
        const val FEED_ROWS = 20
        val FEED_TITLES = listOf(
            "How a canal lock works",
            "Restoring a hand plane from a box of rust, start to finish",
            "Knots",
        )
        const val WAIT_MS = 10_000L
        const val CARDS_FIT = 0.7f
        const val LARGE_CARDS_FIT = 0.5f
    }
}
