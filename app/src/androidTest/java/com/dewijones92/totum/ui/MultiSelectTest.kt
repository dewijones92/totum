package com.dewijones92.totum.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.dewijones92.totum.R
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.di.fake.FakeAppContainer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceActivity
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.theme.TotumTheme
import com.dewijones92.totum.ui.common.LocalSnackbarOffers
import com.dewijones92.totum.ui.common.MediaItemRow
import com.dewijones92.totum.ui.common.ProvidePlayStates
import com.dewijones92.totum.ui.common.SELECTION_ACTIONS_TAG
import com.dewijones92.totum.ui.common.SELECTION_BAR_TAG
import com.dewijones92.totum.ui.common.SelectableList
import com.dewijones92.totum.ui.common.mediaBulkActions
import com.dewijones92.totum.ui.common.rememberSelection
import com.dewijones92.totum.ui.common.rememberSnackbarOffers
import com.dewijones92.totum.ui.playlist.LocalPlaylistsScreen
import com.dewijones92.totum.ui.podcasts.PodcastFeedScreen
import com.dewijones92.totum.ui.queue.QueueScreen
import com.dewijones92.totum.ui.subscriptions.AllSubscriptionsContent
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Instant

@RunWith(AndroidJUnit4::class)
class MultiSelectTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<ComponentActivity>()

    private val activity get() = composeTestRule.activity

    private fun item(id: String, title: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("https://feeds.example.com/show.rss"),
        title = title,
        publishedAt = null,
        duration = null,
        author = "The Show",
        mediaUrl = HttpUrl.of("https://cdn.example.com/$id.mp3"),
    )

    private val items = listOf(item("a", "Alpha episode"), item("b", "Beta episode"), item("c", "Gamma episode"))

    private fun longPress(title: String) {
        composeTestRule.onNodeWithText(title).performTouchInput { longClick(percentOffset(HOLD_X, HOLD_Y)) }
        composeTestRule.waitForIdle()
    }

    private fun reveal(title: String): SemanticsNodeInteraction {
        composeTestRule.onAllNodes(hasScrollToIndexAction() and !hasTestTag(SELECTION_ACTIONS_TAG)).onFirst()
            .performScrollToNode(hasText(title))
        return composeTestRule.onNodeWithText(title)
    }

    private fun count(n: Int) = activity.resources.getQuantityString(R.plurals.selected_count, n, n)

    private fun filterBy(text: String) = composeTestRule.typeInListFilter(text) { composeTestRule.waitForIdle() }

    private fun showPlainList(container: FakeAppContainer) {
        composeTestRule.setContent {
            TotumTheme {
                ProvidePlayStates(container, onOpenSource = {}) {
                    val selection = rememberSelection("test")
                    SelectableList(selection, items, items, { it.id.value }, mediaBulkActions()) {
                        LazyColumn {
                            items(items, key = { it.id.value }) {
                                MediaItemRow(
                                    item = it,
                                    subtitleLines = emptyList(),
                                    pillar = MediaKind.PODCAST,
                                    onPlay = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
    }

    @Test
    fun `long press starts selecting and taps then add or remove rows`() {
        showPlainList(FakeAppContainer())

        longPress("Alpha episode")
        composeTestRule.onNodeWithText(count(1)).assertExists()
        composeTestRule.onAllNodesWithContentDescription(activity.getString(R.string.queue_menu)).assertCountEquals(0)

        composeTestRule.onNodeWithText("Gamma episode").performClick()
        composeTestRule.onNodeWithText(count(2)).assertExists()

        composeTestRule.onNodeWithText("Alpha episode").performClick()
        composeTestRule.onNodeWithText(count(1)).assertExists()
    }

    @Test
    fun `back ends selecting rather than leaving the screen`() {
        showPlainList(FakeAppContainer())
        longPress("Beta episode")

        composeTestRule.runOnUiThread { activity.onBackPressedDispatcher.onBackPressed() }
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithTag(SELECTION_BAR_TAG).assertCountEquals(0)
        assertTrue(!activity.isFinishing)
    }

    @Test
    fun `add to queue and play next keep the order of the list`() {
        val container = FakeAppContainer()
        showPlainList(container)
        longPress("Alpha episode")
        composeTestRule.onNodeWithText("Gamma episode").performClick()

        composeTestRule.onNodeWithText(activity.getString(R.string.queue_add)).performClick()
        composeTestRule.waitUntil(TIMEOUT_MS) { container.playbackQueue.state.value.entries.size == 2 }
        assertEquals(listOf("a", "c"), container.playbackQueue.state.value.entries.map { it.item.item.id.value })
        composeTestRule.onAllNodesWithTag(SELECTION_BAR_TAG).assertCountEquals(0)

        longPress("Beta episode")
        composeTestRule.onNodeWithText("Alpha episode").performClick()
        composeTestRule.onNodeWithText(activity.getString(R.string.queue_play_next)).performClick()
        composeTestRule.waitUntil(TIMEOUT_MS) { container.playbackQueue.state.value.entries.size == 3 }
        assertEquals(
            "play next puts the chosen items first, in list order",
            listOf("a", "b", "c"),
            container.playbackQueue.state.value.entries.map { it.item.item.id.value },
        )
    }

    @Test
    fun `in the queue several rows move to the top together in order and can be removed together`() {
        val container = FakeAppContainer()
        val queued = listOf("One", "Two", "Three", "Four").mapIndexed { i, t ->
            PlayableItem(item("q$i", t), PlayHandle.Podcast())
        }
        container.playbackQueue.playAll(queued)
        composeTestRule.setContent {
            TotumTheme { ProvidePlayStates(container, onOpenSource = {}) { QueueScreen(container) } }
        }
        composeTestRule.waitForIdle()
        fun order() = container.playbackQueue.state.value.entries.map { it.item.item.title }

        longPress("Two")
        reveal("Four").performClick()
        composeTestRule.onNodeWithText(activity.getString(R.string.queue_move_to_top)).performClick()
        composeTestRule.waitUntil(TIMEOUT_MS) { order().first() == "Two" }
        assertEquals(listOf("Two", "Four", "One", "Three"), order())

        reveal("One")
        longPress("One")
        reveal("Three").performClick()
        composeTestRule.onNodeWithText(activity.getString(R.string.queue_remove)).performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithText(activity.getString(R.string.queue_remove)).onLast().performClick()
        composeTestRule.waitUntil(TIMEOUT_MS) { order().size == 2 }
        assertEquals(listOf("Two", "Four"), order())
    }

    @Test
    fun `select all takes only what the filter shows`() {
        val feedUrl = HttpUrl.of("https://feeds.example.com/show.rss")
        val feed = MediaSource.PodcastFeed(SourceId(feedUrl.value), "The Show", feedUrl)
        val container = FakeAppContainer(
            podcastRepository = FakePodcastRepository(
                initialSubscriptions = listOf(Subscription(feed, Instant.EPOCH)),
                initialEpisodes = items,
            ),
        )
        composeTestRule.setContent {
            TotumTheme {
                ProvidePlayStates(container, onOpenSource = {}) { PodcastFeedScreen(container, feed, onBack = {}) }
            }
        }
        composeTestRule.waitForIdle()

        filterBy("gamma")
        composeTestRule.waitForIdle()
        longPress("Gamma episode")
        composeTestRule.onNodeWithText(activity.getString(R.string.select_all)).performClick()

        composeTestRule.onNodeWithText(count(1)).assertExists()
    }

    @Test
    fun `deleting several playlists deletes them at once and Undo puts them back with their items`() {
        val container = FakeAppContainer()
        val store = container.localPlaylistStore
        val host = SnackbarHostState()
        runBlocking {
            val road = store.create("Road trip")
            store.create("Gym")
            val sleep = store.create("Sleep")
            store.addItem(road, PlayableItem(item("a", "Alpha episode"), PlayHandle.Podcast()))
            store.addItem(sleep, PlayableItem(item("b", "Beta episode"), PlayHandle.Podcast()))
        }
        composeTestRule.setContent {
            TotumTheme {
                CompositionLocalProvider(LocalSnackbarOffers provides rememberSnackbarOffers(host)) {
                    ProvidePlayStates(container, onOpenSource = {}) {
                        LocalPlaylistsScreen(container, onBack = {}, onOpen = {})
                    }
                }
            }
        }
        composeTestRule.waitForIdle()
        fun names() = runBlocking { store.observePlaylists().first().map { it.name } }.sorted()
        fun itemCounts() = runBlocking { store.observePlaylists().first().associate { it.name to it.itemCount } }

        longPress("Road trip")
        composeTestRule.onNodeWithText("Sleep").performClick()
        composeTestRule.onNodeWithText(activity.getString(R.string.playlist_delete)).performClick()
        composeTestRule.waitUntil(TIMEOUT_MS) { names().size == 1 }
        assertEquals("no confirmation is asked", listOf("Gym"), names())

        composeTestRule.waitUntil(TIMEOUT_MS) { host.currentSnackbarData != null }
        composeTestRule.runOnUiThread { host.currentSnackbarData?.performAction() }
        composeTestRule.waitUntil(TIMEOUT_MS) { names().size == 3 }

        assertEquals(listOf("Gym", "Road trip", "Sleep"), names())
        assertEquals(mapOf("Road trip" to 1, "Gym" to 0, "Sleep" to 1), itemCounts())
    }

    @Test
    fun `unsubscribing several sources asks first and hands over exactly those`() {
        val show = MediaSource.PodcastFeed(SourceId("s1"), "A Show", HttpUrl.of("https://f.example.com/1.rss"))
        val channel = MediaSource.VideoChannel(
            SourceId("c1"),
            "A Channel",
            HttpUrl.of("https://www.youtube.com/channel/UC1")
        )
        val other = MediaSource.VideoChannel(
            SourceId("c2"),
            "Other Channel",
            HttpUrl.of("https://www.youtube.com/channel/UC2")
        )
        var unsubscribed: List<MediaSource>? = null
        composeTestRule.setContent {
            TotumTheme {
                AllSubscriptionsContent(
                    sources = listOf(
                        SourceActivity(show, null),
                        SourceActivity(channel, null),
                        SourceActivity(other, null)
                    ),
                    onBack = {},
                    onUnsubscribe = { unsubscribed = it },
                    onOpen = {},
                )
            }
        }
        composeTestRule.waitForIdle()

        longPress("A Show")
        composeTestRule.onNodeWithText("A Channel").performClick()
        composeTestRule.onNodeWithText(activity.getString(R.string.channel_unsubscribe)).performClick()
        assertEquals("nothing happens before confirming", null, unsubscribed)
        composeTestRule.onAllNodesWithText(activity.getString(R.string.channel_unsubscribe))[1].performClick()
        composeTestRule.waitForIdle()

        assertEquals(listOf(show, channel), unsubscribed)
    }

    @Test
    fun `holding the drag grip reorders rather than starting a selection`() {
        val container = FakeAppContainer()
        container.playbackQueue.playAll(
            listOf("One", "Two").mapIndexed { i, t -> PlayableItem(item("g$i", t), PlayHandle.Podcast()) }
        )
        composeTestRule.setContent {
            TotumTheme { ProvidePlayStates(container, onOpenSource = {}) { QueueScreen(container) } }
        }
        composeTestRule.waitUntil(FIRST_SHOWN_MS) {
            composeTestRule.onAllNodesWithContentDescription(
                activity.getString(R.string.queue_reorder),
                useUnmergedTree = true
            ).fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onAllNodesWithContentDescription(
            activity.getString(R.string.queue_reorder),
            useUnmergedTree = true
        )[0]
            .performTouchInput { longClick() }
        composeTestRule.waitForIdle()

        composeTestRule.onAllNodesWithTag(SELECTION_BAR_TAG).assertCountEquals(0)
    }

    @Test
    fun `adding many to a playlist saves every one of them`() {
        val base = com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore()
        val slow = object : com.dewijones92.totum.data.playlist.LocalPlaylistStore by base {
            override suspend fun addItem(id: com.dewijones92.totum.domain.PlaylistId, item: PlayableItem): Boolean {
                kotlinx.coroutines.delay(DISK_WRITE_MS)
                return base.addItem(id, item)
            }
        }
        val container = FakeAppContainer(localPlaylistStore = slow)
        val many = (1..12).map { item("m$it", "Track $it") }
        composeTestRule.setContent {
            TotumTheme {
                ProvidePlayStates(container, onOpenSource = {}) {
                    val selection = rememberSelection("test")
                    SelectableList(selection, many, many, { it.id.value }, mediaBulkActions()) {
                        LazyColumn {
                            items(
                                many,
                                key = { it.id.value }
                            ) {
                                MediaItemRow(
                                    item = it,
                                    subtitleLines = emptyList(),
                                    pillar = MediaKind.PODCAST,
                                    onPlay = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        longPress("Track 1")
        composeTestRule.onNodeWithText(activity.getString(R.string.select_all)).performClick()
        composeTestRule.onNodeWithText(activity.getString(R.string.playlist_add_to)).performClick()
        composeTestRule.onNodeWithText(activity.getString(R.string.playlist_new_name)).performTextInput("Mix")
        composeTestRule.onNodeWithText(activity.getString(R.string.playlist_create_add)).performClick()
        val store = container.localPlaylistStore
        composeTestRule.waitUntil(TIMEOUT_MS) {
            runBlocking {
                store.observePlaylists().first().firstOrNull()?.let { store.observeItems(it.id).first().size } == 12
            }
        }
    }

    @Test
    fun `select all in the queue leaves a collapsed group alone`() {
        val container = FakeAppContainer()
        val season = com.dewijones92.totum.data.queue.QueueGroup(id = "season-1", title = "A Season")
        container.playbackQueue.playAll(
            listOf("E01", "E02", "E03").map { PlayableItem(item(it, it), PlayHandle.Podcast()) },
            group = season,
        )
        container.playbackQueue.playAll(listOf(PlayableItem(item("x", "Something else"), PlayHandle.Podcast())))
        composeTestRule.setContent {
            TotumTheme { ProvidePlayStates(container, onOpenSource = {}) { QueueScreen(container) } }
        }
        composeTestRule.waitForIdle()
        val visibleRows = container.playbackQueue.state.value.entries.count { it.group == null }
        composeTestRule.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(0)

        composeTestRule.onNodeWithTag(com.dewijones92.totum.ui.queue.queueGroupHeaderTag(season.id)).performClick()
        composeTestRule.waitForIdle()
        longPress("Something else")
        composeTestRule.onNodeWithText(activity.getString(R.string.select_all)).performClick()

        composeTestRule.onNodeWithText(count(visibleRows)).assertExists()
        composeTestRule.onAllNodesWithText(activity.getString(R.string.queue_add)).assertCountEquals(0)
    }

    @Test
    fun `bulk download opens the sheet with the selection to ask sound or video and the quality`() {
        val asked = mutableListOf<String>()
        var sheetTitle: String? = null
        val recorder = object : com.dewijones92.totum.ui.common.ItemActions {
            override fun queue(items: List<MediaItem>, next: Boolean) = Unit
            override fun addToPlaylist(items: List<MediaItem>) = Unit
            override fun peek(item: MediaItem) = Unit
            override fun download(item: MediaItem, audioOnly: Boolean) = Unit
            override fun downloadSome(items: List<MediaItem>, title: String) {
                asked += items.map { it.id.value }
                sheetTitle = title
            }
            override fun deleteDownload(id: MediaItemId) = Unit
            override fun setPlayed(id: MediaItemId, played: Boolean) = Unit
            override fun sourceLink(item: MediaItem): (() -> Unit)? = null
            override val audioMode: Boolean = false
            override fun switchMode(item: MediaItem) = Unit
        }
        val downloaded = androidx.compose.runtime.mutableStateOf(
            mapOf(MediaItemId("a") to com.dewijones92.totum.domain.DownloadState.Downloaded("/x/a.mp3")),
        )
        composeTestRule.setContent {
            TotumTheme {
                androidx.compose.runtime.CompositionLocalProvider(
                    com.dewijones92.totum.ui.common.LocalItemActions provides recorder,
                    com.dewijones92.totum.ui.common.LocalDownloadStates provides downloaded,
                ) {
                    val selection = rememberSelection("test")
                    SelectableList(selection, items, items, { it.id.value }, mediaBulkActions()) {
                        LazyColumn {
                            items(
                                items,
                                key = { it.id.value }
                            ) {
                                MediaItemRow(
                                    item = it,
                                    subtitleLines = emptyList(),
                                    pillar = MediaKind.PODCAST,
                                    onPlay = {}
                                )
                            }
                        }
                    }
                }
            }
        }
        composeTestRule.waitForIdle()

        longPress("Alpha episode")
        composeTestRule.onNodeWithText("Beta episode").performClick()
        val download = activity.getString(R.string.download_bulk_choose)
        composeTestRule.onNodeWithTag(SELECTION_ACTIONS_TAG).performScrollToNode(hasText(download))
        composeTestRule.onNodeWithText(download).performClick()
        composeTestRule.waitForIdle()

        assertEquals("the sheet gets the whole selection; it unticks what is on the phone", listOf("a", "b"), asked)
        assertEquals("2 selected items", sheetTitle)
    }

    @Test
    fun `a filter that briefly matches nothing does not lose the selection`() {
        val container = FakeAppContainer()
        runBlocking { items.forEach { container.playHistoryStore.record(PlayableItem(it, PlayHandle.Podcast())) } }
        composeTestRule.setContent {
            TotumTheme {
                ProvidePlayStates(container, onOpenSource = {}) {
                    com.dewijones92.totum.ui.history.PlayHistoryScreen(container, onBack = {})
                }
            }
        }
        composeTestRule.waitForIdle()

        longPress("Beta episode")
        filterBy("zzzq")
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithContentDescription(activity.getString(R.string.filter_clear)).performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText(count(1)).assertExists()
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val FIRST_SHOWN_MS = 15_000L
        const val DISK_WRITE_MS = 30L
        const val HOLD_X = 0.1f
        const val HOLD_Y = 0.5f
    }
}
