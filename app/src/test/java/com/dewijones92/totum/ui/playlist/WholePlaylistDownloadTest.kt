package com.dewijones92.totum.ui.playlist

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.LocalPlaylist
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.OfflineCount
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.CollectionDownloads
import com.dewijones92.totum.downloads.DownloadChooser
import com.dewijones92.totum.downloads.EpisodeDownloads
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.playlists.PlaylistVideosResult
import com.dewijones92.totum.innertube.playlists.fake.FakeYouTubePlaylists
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.stars.STARRED_PLAYLIST
import com.dewijones92.totum.stars.STARRED_PLAYLIST_NAME
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WholePlaylistDownloadTest {

    private val dispatcher = StandardTestDispatcher()
    private val downloads = FakeDownloadManager()
    private val store = InMemoryLocalPlaylistStore()
    private val account = FakeYouTubePlaylists()

    @Before fun setMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After fun resetMainDispatcher() = Dispatchers.resetMain()

    private fun page(vararg ids: String, next: String? = null) =
        PlaylistVideosResult.Success(Page(ids.map(::listed), next?.let(::PageToken)))

    private fun listed(id: String) = FeedVideo(
        videoId = id,
        title = id,
        author = null,
        durationSeconds = null,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private fun song(id: String): PlayableItem {
        val url = HttpUrl.of("https://www.youtube.com/watch?v=$id")
        val item = MediaItem(
            MediaItemId(id),
            SourceId("ch"),
            id,
            publishedAt = null,
            duration = null,
            mediaUrl = url,
            contentKind = MediaContentKind.MUSIC,
        )
        return PlayableItem(item, PlayHandle.Video(url))
    }

    private fun queue(): PlaybackQueue {
        val controller = FakePlaybackController()
        return PlaybackQueue(
            controller,
            VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            CoroutineScope(dispatcher),
            InMemoryQueueStore(),
        )
    }

    private fun TestScope.accountPage(kind: MediaContentKind? = null): PlaylistViewModel {
        val model = PlaylistViewModel("PL123", "Mix", account, queue(), downloads, kind)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.uiState.collect {} }
        advanceUntilIdle()
        return model
    }

    private fun TestScope.starredPage(): LocalPlaylistDetailViewModel {
        val model = LocalPlaylistDetailViewModel(
            id = STARRED_PLAYLIST,
            store = store,
            queue = queue(),
            downloads = downloads,
            accountLikes = account,
            playlistRemovals = PlaylistRemovals(store, backgroundScope) { _, _ -> },
        )
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.offline.collect {} }
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.moreToRead.collect {} }
        advanceUntilIdle()
        return model
    }

    private fun CollectionDownloads.Found.ids() = items.map { it.item.id.value }

    @Test
    fun `an account playlist is read to its last page, going on from the page on screen`() = runTest(dispatcher) {
        account.videosByToken = mapOf(
            null to page("a", "b", next = "2"),
            "2" to page("c", next = "3"),
            "3" to page("d"),
        )
        val model = accountPage(MediaContentKind.MUSIC)
        assertEquals("only the first page is on screen", 2, model.uiState.value.videos.size)
        assertTrue(model.uiState.value.canLoadMore)
        val counts = mutableListOf<Int>()

        val found = model.everything { counts += it }
        advanceUntilIdle()

        assertEquals(listOf("a", "b", "c", "d"), found.ids())
        assertTrue(found.whole)
        assertTrue("they are songs", found.items.all { it.item.contentKind == MediaContentKind.MUSIC })
        assertEquals(listOf(3, 4), counts)
        assertEquals("no page is asked for twice", listOf(null, "2", "3"), account.requestedTokens.map { it?.value })
        assertEquals("the page shows them all too", 4, model.uiState.value.videos.size)
        assertEquals(OfflineCount(4, 0, 0), model.uiState.value.offline)
        assertFalse(model.uiState.value.canLoadMore)
    }

    @Test
    fun `a playlist that fails part-way says it is not the whole and can go on from there`() = runTest(dispatcher) {
        account.videosByToken = mapOf(null to page("a", next = "2"), "2" to page("b", next = "3"))
        val model = accountPage()

        val part = model.everything {}
        advanceUntilIdle()

        assertEquals(listOf("a", "b"), part.ids())
        assertFalse(part.whole)
        assertTrue("the rest can still be asked for", model.uiState.value.canLoadMore)
        assertTrue("the list says that a page is missing", model.uiState.value.nextPageFailed)
        assertFalse(model.uiState.value.loadingMore)

        account.videosByToken = mapOf("3" to page("c"))
        val whole = model.everything {}

        assertEquals(listOf("a", "b", "c"), whole.ids())
        assertTrue(whole.whole)
    }

    @Test
    fun `starred takes every page of the account's likes as well as what is starred here`() = runTest(dispatcher) {
        store.ensure(STARRED_PLAYLIST, STARRED_PLAYLIST_NAME)
        store.addItem(STARRED_PLAYLIST, song("here"))
        account.videosByToken = mapOf(null to page("here", "l1", next = "2"), "2" to page("l2"))
        val model = starredPage()
        assertTrue("one page of likes is not all of them", model.moreToRead.value)
        assertEquals(2, model.offline.value.total)

        val found = model.everything {}
        advanceUntilIdle()

        assertEquals(listOf("here", "l1", "l2"), found.ids())
        assertTrue(found.whole)
        assertFalse(model.moreToRead.value)
        assertEquals(3, model.offline.value.total)
    }

    @Test
    fun `signed out, starred is just what is starred here and that is the whole of it`() = runTest(dispatcher) {
        store.ensure(STARRED_PLAYLIST, STARRED_PLAYLIST_NAME)
        store.addItem(STARRED_PLAYLIST, song("here"))
        account.videos = PlaylistVideosResult.SignedOut
        val model = starredPage()

        assertFalse(model.moreToRead.value)
        assertEquals(CollectionDownloads.Found(listOf(song("here")), whole = true), model.everything {})
    }

    @Test
    fun `signing in after starred was opened, a read that is cut short is a part, not the whole`() =
        runTest(dispatcher) {
            store.ensure(STARRED_PLAYLIST, STARRED_PLAYLIST_NAME)
            store.addItem(STARRED_PLAYLIST, song("here"))
            account.videos = PlaylistVideosResult.SignedOut
            val model = starredPage()

            account.videos = PlaylistVideosResult.Failure("no route to host")
            assertFalse("signed in now, but the likes would not load", model.everything {}.whole)

            account.videosByToken = mapOf(null to page("l1", next = "2"))
            val part = model.everything {}
            advanceUntilIdle()

            assertEquals(listOf("here", "l1"), part.ids())
            assertFalse(part.whole)
            assertTrue(model.moreToRead.value)

            account.videosByToken = mapOf("2" to PlaylistVideosResult.SignedOut)
            assertFalse("signed out half-way through is a part too", model.everything {}.whole)
        }

    @Test
    fun `likes that will not load make starred a part, not the whole`() = runTest(dispatcher) {
        store.ensure(STARRED_PLAYLIST, STARRED_PLAYLIST_NAME)
        store.addItem(STARRED_PLAYLIST, song("here"))
        account.videos = PlaylistVideosResult.Failure("no route to host")
        val model = starredPage()

        assertTrue(model.moreToRead.value)
        assertFalse(model.everything {}.whole)
    }

    @Test
    fun `each playlist's row counts what is on the phone, and downloading several fetches a shared song once`() =
        runTest(dispatcher) {
            val road = store.create("Road")
            val sleep = store.create("Sleep")
            listOf("a", "b").forEach { store.addItem(road, song(it)) }
            listOf("b", "c").forEach { store.addItem(sleep, song(it)) }
            downloads.download(song("a"), audioOnly = true)
            downloads.requested.clear()
            val model = LocalPlaylistsViewModel(store, downloads, PlaylistRemovals(store, backgroundScope) { _, _ -> })
            backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { model.offline.collect {} }
            advanceUntilIdle()
            assertEquals(mapOf(road to OfflineCount(2, 1, 0), sleep to OfflineCount(2, 0, 0)), model.offline.value)

            val chooser = DownloadChooser(InMemoryAppPreferences(), downloads, this)
            val collections = CollectionDownloads(downloads, EpisodeDownloads(downloads, this), chooser, this)
            collections.ask("2 playlists", "a test") { model.everythingIn(listOf(chosen(road), chosen(sleep))) }
            advanceUntilIdle()
            collections.confirm(collections.confirming.value!!)
            advanceUntilIdle()

            assertEquals(listOf("b", "c"), downloads.requested.map { it.first.value })
            assertTrue(model.offline.value.values.all { it.complete })
        }

    @Test
    fun `taking an item out of a playlist or deleting the playlist keeps its download`() = runTest(dispatcher) {
        val road = store.create("Road")
        listOf("a", "b").forEach { store.addItem(road, song(it)) }
        listOf("a", "b").forEach { downloads.download(song(it), audioOnly = true) }

        store.removeItem(road, MediaItemId("a"))
        PlaylistRemovals(store, this, { _, _ -> }).delete(listOf(chosen(road)))
        advanceUntilIdle()

        assertTrue(store.observePlaylists().first().isEmpty())
        val states = downloads.observeDownloads().first()
        assertTrue(listOf("a", "b").all { states[MediaItemId(it)] is DownloadState.Downloaded })
    }

    private fun chosen(id: PlaylistId) = LocalPlaylist(id, id.value, 2)
}
