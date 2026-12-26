package com.dewijones92.totum.ui.channel

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.ChannelVideosResult
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.group.FakeSourceGroupStore
import com.dewijones92.totum.data.group.GroupFeed
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.di.GroupServices
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.channel.ChannelPlaylists
import com.dewijones92.totum.innertube.channel.ChannelVideos
import com.dewijones92.totum.innertube.channel.YouTubeChannel
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.playlists.Playlist
import com.dewijones92.totum.innertube.subscriptions.fake.FakeYouTubeSubscriptions
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.ui.common.toMediaItem
import com.dewijones92.totum.video.AccountSubscriptions
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
class ChannelTabsReloadTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    private val channel = MediaSource.VideoChannel(
        SourceId("chan"),
        "A channel",
        HttpUrl.of("https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"),
    )

    private val handleOnly = MediaSource.VideoChannel(
        SourceId("handle"),
        "A handle",
        HttpUrl.of("https://www.youtube.com/@handle"),
    )

    private fun video(id: String, publishedText: String? = null) = FeedVideo(
        videoId = id,
        title = "video $id",
        author = "A channel",
        durationSeconds = 60,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
        publishedText = publishedText,
    )

    private inner class Script {
        var videos: suspend () -> ChannelVideos = { ChannelVideos.Failure("unscripted") }
        var shorts: suspend () -> ChannelVideos = { ChannelVideos.Failure("unscripted") }
        var streams: suspend (PageToken?) -> ChannelVideos = { ChannelVideos.Success(Page.empty()) }
        val order = mutableListOf<String>()
        var search: suspend (String, PageToken?) -> ChannelVideos = { query, _ -> ok("found-$query") }
        var playlists: suspend () -> ChannelPlaylists = { ChannelPlaylists.Failure("unscripted") }
        var videoCalls = 0
        var shortsCalls = 0
        var streamsCalls = 0
        var playlistCalls = 0
        var resolve: suspend () -> ChannelVideosResult = { ChannelVideosResult.Failure.Network("offline") }
        var resolveCalls = 0
        val idsAsked = mutableSetOf<String>()
    }

    private val script = Script()

    private val reader = ChannelViewModel.ChannelReader(
        innerTube = object : YouTubeChannel {
            override suspend fun videos(channelId: String, after: PageToken?): ChannelVideos {
                script.videoCalls++
                script.idsAsked += channelId
                script.order += "videos"
                return script.videos()
            }

            override suspend fun shorts(channelId: String, after: PageToken?): ChannelVideos {
                script.shortsCalls++
                script.idsAsked += channelId
                return script.shorts()
            }

            override suspend fun streams(channelId: String, after: PageToken?): ChannelVideos {
                script.streamsCalls++
                script.idsAsked += channelId
                script.order += "streams"
                return script.streams(after)
            }

            override suspend fun search(channelId: String, query: String, after: PageToken?): ChannelVideos {
                script.idsAsked += channelId
                return script.search(query, after)
            }

            override suspend fun playlists(channelId: String, after: PageToken?): ChannelPlaylists {
                script.playlistCalls++
                script.idsAsked += channelId
                return script.playlists()
            }
        },
        fallback = object : ChannelRepository {
            override suspend fun fetchChannelVideos(channelUrl: HttpUrl): ChannelVideosResult {
                script.resolveCalls++
                return script.resolve()
            }
        },
        accountProgress = { null },
    )

    private var clockMs = 0L

    private fun TestScope.viewModel(source: MediaSource.VideoChannel = channel): ChannelViewModel {
        val scope: CoroutineScope = backgroundScope
        val account = YouTubeAccount(
            FakeYouTubeAuth(),
            InMemoryTokenStore(OAuthTokens(AccessToken("at"), RefreshToken("rt"), expiresAtEpochSeconds = 3_600)),
            nowEpochSeconds = { 0 },
        )
        val controller = FakePlaybackController()
        val model = ChannelViewModel(
            source = source,
            reader = reader,
            queue = PlaybackQueue(
                controller,
                VideoPlaybackLauncher(
                    VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                    controller,
                    FakeYouTubeWatchHistory(),
                    InMemoryPlayHistoryStore(),
                ),
                scope,
                InMemoryQueueStore(),
            ),
            accountSubscriptions = AccountSubscriptions(
                FakeYouTubeSubscriptions(),
                FakeYouTubeActions(),
                account,
                scope,
            ),
            downloads = FakeDownloadManager(),
            groups = GroupServices(FakeSourceGroupStore(emptyList()), GroupFeed { emptyList() }, { _, _ -> }),
            now = { clockMs },
        )
        backgroundScope.launch { model.uiState.collect {} }
        return model
    }

    private fun ChannelViewModel.titles(tab: ChannelViewModel.Tab): List<String> = when (tab) {
        ChannelViewModel.Tab.VIDEOS -> uiState.value.videos.items.map { it.title }
        ChannelViewModel.Tab.SHORTS -> uiState.value.shorts.items.map { it.title }
        ChannelViewModel.Tab.LIVE -> uiState.value.live.items.map { it.title }
        ChannelViewModel.Tab.PLAYLISTS -> uiState.value.playlists.items.map { it.title }
        ChannelViewModel.Tab.SEARCH -> uiState.value.searchResults.items.map { it.title }
    }

    private fun ok(vararg ids: String) = ChannelVideos.Success(Page.last(ids.map(::video)))

    @Test
    fun `videos opened again within five minutes are reused, not fetched`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        val model = viewModel()
        testScheduler.advanceUntilIdle()

        clockMs += STALE_MS - 1
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        assertEquals(1, script.videoCalls)
        assertEquals(listOf("video a"), model.titles(ChannelViewModel.Tab.VIDEOS))
    }

    @Test
    fun `videos opened again at five minutes are fetched afresh and the new list replaces the old`() =
        runTest(dispatcher) {
            script.videos = { ok("a") }
            val model = viewModel()
            testScheduler.advanceUntilIdle()

            script.videos = { ok("new", "a") }
            clockMs += STALE_MS
            model.refreshOnEntry()
            testScheduler.advanceUntilIdle()

            assertEquals(2, script.videoCalls)
            assertEquals(listOf("video new", "video a"), model.titles(ChannelViewModel.Tab.VIDEOS))
        }

    @Test
    fun `the old list stays on screen under a progress bar while the refresh runs`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        val model = viewModel()
        testScheduler.advanceUntilIdle()
        val gate = CompletableDeferred<Unit>()
        script.videos = {
            gate.await()
            ok("fresh")
        }

        clockMs += STALE_MS
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        val during = model.uiState.value.videos
        assertTrue(during.loading)
        assertEquals(listOf("video a"), model.titles(ChannelViewModel.Tab.VIDEOS))
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertFalse(model.uiState.value.videos.loading)
        assertEquals(listOf("video fresh"), model.titles(ChannelViewModel.Tab.VIDEOS))
    }

    @Test
    fun `a refresh that fails keeps the list and shows no error`() = runTest(dispatcher) {
        script.videos = { ok("a", "b") }
        val model = viewModel()
        testScheduler.advanceUntilIdle()
        script.videos = { ChannelVideos.Failure("offline") }

        clockMs += STALE_MS
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        val state = model.uiState.value.videos
        assertEquals(2, script.videoCalls)
        assertEquals(listOf("video a", "video b"), model.titles(ChannelViewModel.Tab.VIDEOS))
        assertFalse(state.error)
        assertFalse(state.loading)
        assertTrue(state.loaded)
    }

    @Test
    fun `a refresh that fails with nothing to keep shows the error`() = runTest(dispatcher) {
        val model = viewModel()
        testScheduler.advanceUntilIdle()
        assertTrue(model.uiState.value.videos.error)

        clockMs += STALE_MS
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        assertTrue(model.uiState.value.videos.error)
        assertEquals(2, script.videoCalls)
    }

    @Test
    fun `a first load that failed is retried on the next entry however recent it was`() = runTest(dispatcher) {
        val model = viewModel()
        testScheduler.advanceUntilIdle()
        assertTrue(model.uiState.value.videos.error)

        script.videos = { ok("a") }
        clockMs += 1_000
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        assertEquals(2, script.videoCalls)
        assertEquals(listOf("video a"), model.titles(ChannelViewModel.Tab.VIDEOS))
        assertFalse(model.uiState.value.videos.error)
    }

    @Test
    fun `entering while a load is still running does not start another`() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        script.videos = {
            gate.await()
            ok("a")
        }
        val model = viewModel()
        testScheduler.advanceUntilIdle()

        clockMs += STALE_MS
        model.refreshOnEntry()
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        assertEquals(1, script.videoCalls)
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(1, script.videoCalls)
    }

    @Test
    fun `entering never loads a tab nobody has opened`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        val model = viewModel()
        testScheduler.advanceUntilIdle()

        clockMs += STALE_MS
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        assertEquals(0, script.shortsCalls)
        assertEquals(0, script.playlistCalls)
    }

    @Test
    fun `shorts load on first selecting the tab, are reused under five minutes and fetched again after`() =
        runTest(dispatcher) {
            script.videos = { ok("a") }
            script.shorts = { ok("s1") }
            val model = viewModel()
            testScheduler.advanceUntilIdle()

            model.selectTab(ChannelViewModel.Tab.SHORTS)
            testScheduler.advanceUntilIdle()
            assertEquals(1, script.shortsCalls)
            assertEquals(listOf("video s1"), model.titles(ChannelViewModel.Tab.SHORTS))

            clockMs += STALE_MS - 1
            model.selectTab(ChannelViewModel.Tab.VIDEOS)
            model.selectTab(ChannelViewModel.Tab.SHORTS)
            testScheduler.advanceUntilIdle()
            assertEquals(1, script.shortsCalls)

            script.shorts = { ok("s2") }
            clockMs += 1
            model.selectTab(ChannelViewModel.Tab.SHORTS)
            testScheduler.advanceUntilIdle()
            assertEquals(2, script.shortsCalls)
            assertEquals(listOf("video s2"), model.titles(ChannelViewModel.Tab.SHORTS))
        }

    @Test
    fun `a shorts refresh that fails keeps the shorts`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        script.shorts = { ok("s1", "s2") }
        val model = viewModel()
        model.selectTab(ChannelViewModel.Tab.SHORTS)
        testScheduler.advanceUntilIdle()
        script.shorts = { ChannelVideos.Failure("offline") }

        clockMs += STALE_MS
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        assertEquals(2, script.shortsCalls)
        assertEquals(listOf("video s1", "video s2"), model.titles(ChannelViewModel.Tab.SHORTS))
        assertFalse(model.uiState.value.shorts.error)
    }

    @Test
    fun `entering refreshes a shorts tab that was opened and has gone stale, with the videos`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        script.shorts = { ok("s1") }
        val model = viewModel()
        model.selectTab(ChannelViewModel.Tab.SHORTS)
        testScheduler.advanceUntilIdle()

        clockMs += STALE_MS
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        assertEquals(2, script.videoCalls)
        assertEquals(2, script.shortsCalls)
    }

    @Test
    fun `playlists follow the same rule, reused then reloaded, and a failed refresh keeps them`() =
        runTest(dispatcher) {
            script.videos = { ok("a") }
            script.playlists = { ChannelPlaylists.Success(Page.last(listOf(Playlist("PL1", "first", null, null)))) }
            val model = viewModel()
            model.selectTab(ChannelViewModel.Tab.PLAYLISTS)
            testScheduler.advanceUntilIdle()
            assertEquals(1, script.playlistCalls)

            clockMs += STALE_MS - 1
            model.selectTab(ChannelViewModel.Tab.PLAYLISTS)
            testScheduler.advanceUntilIdle()
            assertEquals(1, script.playlistCalls)

            script.playlists = { ChannelPlaylists.Failure("offline") }
            clockMs += 1
            model.selectTab(ChannelViewModel.Tab.PLAYLISTS)
            testScheduler.advanceUntilIdle()

            assertEquals(2, script.playlistCalls)
            assertEquals(listOf("first"), model.titles(ChannelViewModel.Tab.PLAYLISTS))
            assertFalse(model.uiState.value.playlists.error)
        }

    @Test
    fun `a channel with streams gets a Live tab, one without does not`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        script.streams = { ok("l1", "l2") }
        val streaming = viewModel()
        testScheduler.advanceUntilIdle()
        assertTrue(ChannelViewModel.Tab.LIVE in streaming.uiState.value.tabs)
        assertEquals(listOf("video l1", "video l2"), streaming.titles(ChannelViewModel.Tab.LIVE))

        script.streams = { ok() }
        val quiet = viewModel()
        testScheduler.advanceUntilIdle()
        assertFalse(ChannelViewModel.Tab.LIVE in quiet.uiState.value.tabs)
    }

    @Test
    fun `the Live tab is asked for only once the Videos page has been read`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        script.streams = { ok("l1") }
        viewModel()
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("videos", "streams"), script.order)
    }

    @Test
    fun `selecting a Live tab that turned out empty falls back to Videos`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        val model = viewModel()
        testScheduler.advanceUntilIdle()

        model.selectTab(ChannelViewModel.Tab.LIVE)
        testScheduler.advanceUntilIdle()

        assertEquals(ChannelViewModel.Tab.VIDEOS, model.uiState.value.tab)
    }

    @Test
    fun `a Live tab that cannot be read stays hidden and the Videos tab is untouched`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        script.streams = { ChannelVideos.Failure("offline") }
        val model = viewModel()
        testScheduler.advanceUntilIdle()

        assertFalse(ChannelViewModel.Tab.LIVE in model.uiState.value.tabs)
        assertEquals(listOf("video a"), model.titles(ChannelViewModel.Tab.VIDEOS))
    }

    @Test
    fun `the Live tab pages through the streams with its continuation`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        script.streams = { after ->
            if (after == null) {
                ChannelVideos.Success(Page(listOf(video("l1")), PageToken("older")))
            } else {
                ChannelVideos.Success(Page.last(listOf(video("l2"))))
            }
        }
        val model = viewModel()
        testScheduler.advanceUntilIdle()
        model.selectTab(ChannelViewModel.Tab.LIVE)

        model.loadMore()
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("video l1", "video l2"), model.titles(ChannelViewModel.Tab.LIVE))
        assertEquals(2, script.streamsCalls)
    }

    @Test
    fun `a next page that fails is offered again and the tab goes on from it`() = runTest(dispatcher) {
        var offline = true
        script.videos = { ok("a") }
        script.streams = { after ->
            when {
                after == null -> ChannelVideos.Success(Page(listOf(video("l1")), PageToken("older")))
                offline -> ChannelVideos.Failure("offline")
                else -> ChannelVideos.Success(Page.last(listOf(video("l2"))))
            }
        }
        val model = viewModel()
        testScheduler.advanceUntilIdle()
        model.selectTab(ChannelViewModel.Tab.LIVE)

        model.loadMore()
        testScheduler.advanceUntilIdle()
        assertTrue(model.uiState.value.live.nextPageFailed)

        offline = false
        model.loadMore()
        testScheduler.advanceUntilIdle()

        assertFalse(model.uiState.value.live.nextPageFailed)
        assertEquals(listOf("video l1", "video l2"), model.titles(ChannelViewModel.Tab.LIVE))
    }

    @Test
    fun `a video both pages carry is listed once, though its age reads differently by then`() = runTest(dispatcher) {
        script.videos = { ok("a") }
        script.streams = { after ->
            if (after == null) {
                ChannelVideos.Success(Page(listOf(video("l1"), video("l2", "23 hours ago")), PageToken("older")))
            } else {
                ChannelVideos.Success(Page.last(listOf(video("l2", "1 day ago"), video("l3"))))
            }
        }
        val model = viewModel()
        testScheduler.advanceUntilIdle()
        model.selectTab(ChannelViewModel.Tab.LIVE)

        model.loadMore()
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("video l1", "video l2", "video l3"), model.titles(ChannelViewModel.Tab.LIVE))
    }

    @Test
    fun `a late page of the old search never lands in the new results`() = runTest(dispatcher) {
        val latePage = CompletableDeferred<Unit>()
        script.videos = { ok("a") }
        script.search = { query, after ->
            if (after == null) {
                ChannelVideos.Success(Page(listOf(video("$query-1")), PageToken("$query-more")))
            } else {
                latePage.await()
                ChannelVideos.Success(Page.last(listOf(video("${after.value}-2"))))
            }
        }
        val model = viewModel()
        testScheduler.advanceUntilIdle()
        model.selectTab(ChannelViewModel.Tab.SEARCH)
        model.search("old")
        testScheduler.advanceUntilIdle()
        model.loadMore()
        testScheduler.advanceUntilIdle()

        model.search("new")
        testScheduler.advanceUntilIdle()
        latePage.complete(Unit)
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("video new-1"), model.titles(ChannelViewModel.Tab.SEARCH))
        model.loadMore()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("video new-1", "video new-more-2"), model.titles(ChannelViewModel.Tab.SEARCH))
    }

    @Test
    fun `a stale Live tab is fetched again on entry and a stream that went away takes the tab with it`() =
        runTest(dispatcher) {
            script.videos = { ok("a") }
            script.streams = { ok("l1") }
            val model = viewModel()
            testScheduler.advanceUntilIdle()
            assertTrue(ChannelViewModel.Tab.LIVE in model.uiState.value.tabs)

            script.streams = { ok() }
            clockMs += STALE_MS
            model.refreshOnEntry()
            testScheduler.advanceUntilIdle()

            assertEquals(2, script.streamsCalls)
            assertFalse(ChannelViewModel.Tab.LIVE in model.uiState.value.tabs)
        }

    private fun resolvesTo(id: String) = ChannelVideosResult.Success(
        channelId = id,
        title = "A handle",
        videos = listOf(video("listed").toMediaItem(handleOnly.id)),
    )

    @Test
    fun `a channel known only by handle gets its Live tab once its id is resolved`() = runTest(dispatcher) {
        script.resolve = { resolvesTo(RESOLVED_ID) }
        script.videos = { ok("a") }
        script.streams = { ok("l1") }
        val model = viewModel(handleOnly)
        testScheduler.advanceUntilIdle()

        assertTrue(ChannelViewModel.Tab.LIVE in model.uiState.value.tabs)
        assertEquals(listOf("video l1"), model.titles(ChannelViewModel.Tab.LIVE))
        assertEquals(listOf("videos", "streams"), script.order)
        assertEquals(setOf(RESOLVED_ID), script.idsAsked)
        assertEquals(1, script.resolveCalls)
    }

    @Test
    fun `a channel known only by handle gets its Shorts, playlists and search from the one resolved id`() =
        runTest(dispatcher) {
            script.resolve = { resolvesTo(RESOLVED_ID) }
            script.videos = { ok("a") }
            script.shorts = { ok("s1") }
            script.playlists = { ChannelPlaylists.Success(Page.last(listOf(Playlist("PL1", "first", null, null)))) }
            val model = viewModel(handleOnly)
            testScheduler.advanceUntilIdle()

            model.selectTab(ChannelViewModel.Tab.SHORTS)
            model.selectTab(ChannelViewModel.Tab.PLAYLISTS)
            model.search("cats")
            testScheduler.advanceUntilIdle()

            assertEquals(listOf("video s1"), model.titles(ChannelViewModel.Tab.SHORTS))
            assertEquals(listOf("first"), model.titles(ChannelViewModel.Tab.PLAYLISTS))
            assertEquals(listOf("video found-cats"), model.uiState.value.searchResults.items.map { it.title })
            assertEquals(setOf(RESOLVED_ID), script.idsAsked)
            assertEquals(1, script.resolveCalls)
        }

    @Test
    fun `Shorts picked while the handle is still being resolved wait for it instead of asking twice`() =
        runTest(dispatcher) {
            val gate = CompletableDeferred<Unit>()
            script.resolve = {
                gate.await()
                resolvesTo(RESOLVED_ID)
            }
            script.videos = { ok("a") }
            script.shorts = { ok("s1") }
            val model = viewModel(handleOnly)
            testScheduler.advanceUntilIdle()
            model.selectTab(ChannelViewModel.Tab.SHORTS)
            testScheduler.advanceUntilIdle()
            assertTrue(model.uiState.value.shorts.loading)
            assertEquals(0, script.shortsCalls)

            gate.complete(Unit)
            testScheduler.advanceUntilIdle()

            assertEquals(listOf("video s1"), model.titles(ChannelViewModel.Tab.SHORTS))
            assertEquals(1, script.resolveCalls)
        }

    @Test
    fun `a handle that could not be resolved shows an error on Shorts and Try again looks it up once more`() =
        runTest(dispatcher) {
            script.shorts = { ok("s1") }
            val model = viewModel(handleOnly)
            model.selectTab(ChannelViewModel.Tab.SHORTS)
            testScheduler.advanceUntilIdle()
            assertTrue(model.uiState.value.shorts.error)
            assertEquals(0, script.streamsCalls)

            script.resolve = { resolvesTo(RESOLVED_ID) }
            script.videos = { ok("a") }
            script.streams = { ok("l1") }
            model.retry()
            testScheduler.advanceUntilIdle()

            assertEquals(2, script.resolveCalls)
            assertEquals(listOf("video s1"), model.titles(ChannelViewModel.Tab.SHORTS))
            assertEquals(listOf("video a"), model.titles(ChannelViewModel.Tab.VIDEOS))
            assertTrue(ChannelViewModel.Tab.LIVE in model.uiState.value.tabs)
        }

    @Test
    fun `typing a search and changing tabs on a handle that cannot be resolved looks it up once`() =
        runTest(dispatcher) {
            val model = viewModel(handleOnly)
            testScheduler.advanceUntilIdle()

            listOf("c", "ca", "cat", "cats").forEach { typed ->
                model.search(typed)
                testScheduler.advanceUntilIdle()
                assertTrue(model.uiState.value.searchResults.error)
            }
            ChannelViewModel.Tab.entries.forEach { tab ->
                model.selectTab(tab)
                testScheduler.advanceUntilIdle()
            }
            model.selectTab(ChannelViewModel.Tab.VIDEOS)
            testScheduler.advanceUntilIdle()

            assertEquals(1, script.resolveCalls)
            assertTrue(model.uiState.value.videos.error)
            assertTrue(model.uiState.value.shorts.error)
            assertTrue(model.uiState.value.playlists.error)
        }

    @Test
    fun `Try again on a failed search looks the handle up once more and then searches`() = runTest(dispatcher) {
        val model = viewModel(handleOnly)
        model.selectTab(ChannelViewModel.Tab.SEARCH)
        model.search("cats")
        testScheduler.advanceUntilIdle()
        assertTrue(model.uiState.value.searchResults.error)

        script.resolve = { resolvesTo(RESOLVED_ID) }
        model.retry()
        testScheduler.advanceUntilIdle()

        assertEquals(2, script.resolveCalls)
        assertFalse(model.uiState.value.searchResults.error)
        assertEquals(listOf("video found-cats"), model.uiState.value.searchResults.items.map { it.title })
    }

    @Test
    fun `opening the page again looks an unresolved handle up once more, for every failed tab together`() =
        runTest(dispatcher) {
            script.shorts = { ok("s1") }
            val model = viewModel(handleOnly)
            model.selectTab(ChannelViewModel.Tab.SHORTS)
            testScheduler.advanceUntilIdle()
            assertEquals(1, script.resolveCalls)

            script.resolve = { resolvesTo(RESOLVED_ID) }
            model.refreshOnEntry()
            testScheduler.advanceUntilIdle()

            assertEquals(2, script.resolveCalls)
            assertEquals(listOf("video s1"), model.titles(ChannelViewModel.Tab.SHORTS))
        }

    @Test
    fun `once a handle is resolved a refresh and Try again go to InnerTube without yt-dlp`() = runTest(dispatcher) {
        script.resolve = { resolvesTo(RESOLVED_ID) }
        script.videos = { ok("a") }
        val model = viewModel(handleOnly)
        testScheduler.advanceUntilIdle()

        clockMs = STALE_MS
        script.videos = { ok("b") }
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("video b"), model.titles(ChannelViewModel.Tab.VIDEOS))

        script.videos = { ok("c") }
        model.retry()
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("video c"), model.titles(ChannelViewModel.Tab.VIDEOS))
        assertEquals(3, script.videoCalls)
        assertEquals(1, script.resolveCalls)
    }

    @Test
    fun `a resolved handle keeps yt-dlp's list when InnerTube cannot give the videos`() = runTest(dispatcher) {
        script.resolve = { resolvesTo(RESOLVED_ID) }
        val model = viewModel(handleOnly)
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("video listed"), model.titles(ChannelViewModel.Tab.VIDEOS))
        assertFalse(model.uiState.value.videos.error)
    }

    @Test
    fun `a refresh keeps yt-dlp's list of a resolved handle when InnerTube lists nothing`() = runTest(dispatcher) {
        script.resolve = { resolvesTo(RESOLVED_ID) }
        script.videos = { ok() }
        val model = viewModel(handleOnly)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("video listed"), model.titles(ChannelViewModel.Tab.VIDEOS))

        clockMs = STALE_MS
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()

        assertEquals(2, script.videoCalls)
        assertEquals(listOf("video listed"), model.titles(ChannelViewModel.Tab.VIDEOS))
    }

    private companion object {
        const val RESOLVED_ID = "UCbbbbbbbbbbbbbbbbbbbbbb"
        const val STALE_MS = 5 * 60_000L
    }
}
