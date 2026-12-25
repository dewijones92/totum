package com.dewijones92.totum.ui.playlist

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.playlists.PlaylistVideosResult
import com.dewijones92.totum.innertube.playlists.fake.FakeYouTubePlaylists
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.ui.common.MediaSort
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Paging a YouTube playlist. The continuation was parsed and then thrown away, so a
 * 184-video playlist rendered as a 20-video one with no indication anything was missing.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistPagingTest {

    private val dispatcher = StandardTestDispatcher()
    private val playlists = FakeYouTubePlaylists()
    private val downloads = FakeDownloadManager()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(title: String = "A playlist") = PlaylistViewModel(
        browseId = "PL123",
        title = title,
        playlists = playlists,
        queue = PlaybackQueue(
            FakePlaybackController(),
            launcher(),
            backgroundScope,
            InMemoryQueueStore(),
        ),
        downloads = downloads,
    )

    @Test
    fun `a playlist opened from a bare link takes the name YouTube gives it`() = runTest(dispatcher) {
        playlists.videos = PlaylistVideosResult.Success(Page.last(listOf(video("a"))), title = "Long walks")
        val unnamed = viewModel(title = "")
        val named = viewModel()
        backgroundScope.launch { unnamed.uiState.collect {} }
        backgroundScope.launch { named.uiState.collect {} }
        assertEquals("", unnamed.uiState.value.title)
        advanceUntilIdle()

        assertEquals("Long walks", unnamed.uiState.value.title)
        assertEquals("a name it was opened with is kept", "A playlist", named.uiState.value.title)
    }

    @Test
    fun `an unnamed playlist can be pinned only once YouTube has answered`() = runTest(dispatcher) {
        playlists.videos = PlaylistVideosResult.Success(Page.last(listOf(video("a"))), title = "Long walks")
        val unnamed = viewModel(title = "")
        val named = viewModel()
        backgroundScope.launch { unnamed.uiState.collect {} }
        backgroundScope.launch { named.uiState.collect {} }
        assertFalse("a pin now would be called YouTube playlist for good", unnamed.uiState.value.nameSettled)
        assertTrue("a playlist opened with its name can be pinned at once", named.uiState.value.nameSettled)

        advanceUntilIdle()

        assertTrue(unnamed.uiState.value.nameSettled)
        assertFalse(PlaylistViewModel.UiState(title = "", loading = false, error = true).nameSettled)
        assertTrue(PlaylistViewModel.UiState(title = "", loading = false).nameSettled)
    }

    @Test
    fun `a playlist with a continuation says it can load more`() = runTest(dispatcher) {
        playlists.videos = success(listOf(video("a")), next = "TOKEN")
        val model = viewModel()
        // WhileSubscribed emits nothing without a collector, so uiState would read as its
        // initial (empty) value — this bit three tests before the subscription was added.
        backgroundScope.launch { model.uiState.collect {} }
        advanceUntilIdle()

        val state = model.uiState.value
        assertEquals(1, state.videos.size)
        assertTrue("should offer more", state.canLoadMore)
    }

    @Test
    fun `the last page does not offer more`() = runTest(dispatcher) {
        playlists.videos = success(listOf(video("a")), next = null)
        val model = viewModel()
        // WhileSubscribed emits nothing without a collector, so uiState would read as its
        // initial (empty) value — this bit three tests before the subscription was added.
        backgroundScope.launch { model.uiState.collect {} }
        advanceUntilIdle()

        assertFalse(model.uiState.value.canLoadMore)
    }

    @Test
    fun `loading more appends the next page and threads the token`() = runTest(dispatcher) {
        playlists.videos = success(listOf(video("a")), next = "TOKEN")
        val model = viewModel()
        // WhileSubscribed emits nothing without a collector, so uiState would read as its
        // initial (empty) value — this bit three tests before the subscription was added.
        backgroundScope.launch { model.uiState.collect {} }
        advanceUntilIdle()

        playlists.videos = success(listOf(video("b")), next = null)
        model.loadMore()
        advanceUntilIdle()

        val state = model.uiState.value
        assertEquals(listOf("a", "b"), state.videos.map { it.id.value })
        assertFalse("no further page", state.canLoadMore)
        // The second call must carry the first page's token, or it just refetches page one.
        assertEquals(listOf(null, PageToken("TOKEN")), playlists.requestedTokens)
    }

    /** YouTube returns overlapping pages, and a duplicate LazyColumn key is a crash. */
    @Test
    fun `an overlapping page does not duplicate items`() = runTest(dispatcher) {
        playlists.videos = success(listOf(video("a"), video("b")), next = "TOKEN")
        val model = viewModel()
        // WhileSubscribed emits nothing without a collector, so uiState would read as its
        // initial (empty) value — this bit three tests before the subscription was added.
        backgroundScope.launch { model.uiState.collect {} }
        advanceUntilIdle()

        playlists.videos = success(listOf(video("b"), video("c")), next = null)
        model.loadMore()
        advanceUntilIdle()

        assertEquals(listOf("a", "b", "c"), model.uiState.value.videos.map { it.id.value })
    }

    @Test
    fun `loading more without a token does nothing`() = runTest(dispatcher) {
        playlists.videos = success(listOf(video("a")), next = null)
        val model = viewModel()
        // WhileSubscribed emits nothing without a collector, so uiState would read as its
        // initial (empty) value — this bit three tests before the subscription was added.
        backgroundScope.launch { model.uiState.collect {} }
        advanceUntilIdle()
        playlists.requestedTokens.clear()

        model.loadMore()
        advanceUntilIdle()

        assertEquals(emptyList<PageToken?>(), playlists.requestedTokens)
    }

    /** A failed page keeps what is already on screen rather than emptying the list. */
    @Test
    fun `a failed page keeps the items already loaded`() = runTest(dispatcher) {
        playlists.videos = success(listOf(video("a")), next = "TOKEN")
        val model = viewModel()
        // WhileSubscribed emits nothing without a collector, so uiState would read as its
        // initial (empty) value — this bit three tests before the subscription was added.
        backgroundScope.launch { model.uiState.collect {} }
        advanceUntilIdle()

        playlists.videos = PlaylistVideosResult.Failure("boom")
        model.loadMore()
        advanceUntilIdle()

        val state = model.uiState.value
        assertEquals(listOf("a"), state.videos.map { it.id.value })
        assertFalse("spinner must clear", state.loadingMore)
        assertTrue("the list says that a page is missing", state.nextPageFailed)

        playlists.videos = success(listOf(video("b")), next = null)
        model.loadMore()
        advanceUntilIdle()

        assertFalse(model.uiState.value.nextPageFailed)
    }

    @Test
    fun `a download's progress reaches the page without sorting it again`() = runTest(dispatcher) {
        playlists.videos = success(listOf(video("b"), video("a")), next = null)
        val model = viewModel()
        backgroundScope.launch { model.uiState.collect {} }
        model.setSort(MediaSort.TITLE)
        advanceUntilIdle()
        val before = model.uiState.value

        repeat(5) { tick ->
            downloads.setDownloading(MediaItemId("a"), tick * 10L, 100)
            advanceUntilIdle()
        }

        val after = model.uiState.value
        assertEquals(listOf("a", "b"), after.videos.map { it.id.value })
        assertEquals(MediaSort.TITLE, after.sort)
        assertEquals(1, after.offline.inProgress)
        assertSame("the list was sorted again", before.videos, after.videos)
    }

    private fun success(videos: List<FeedVideo>, next: String?) =
        PlaylistVideosResult.Success(Page(videos, next?.let(::PageToken)))

    private fun video(id: String) = FeedVideo(
        videoId = id,
        title = id,
        author = null,
        durationSeconds = null,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private fun launcher() = VideoPlaybackLauncher(
        VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
        FakePlaybackController(),
        FakeYouTubeWatchHistory(),
        InMemoryPlayHistoryStore(),
    )
}
