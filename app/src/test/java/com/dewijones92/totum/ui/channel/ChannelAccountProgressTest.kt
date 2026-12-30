package com.dewijones92.totum.ui.channel

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.common.isYouTubeChannelId
import com.dewijones92.totum.data.channel.ChannelRepository
import com.dewijones92.totum.data.channel.ChannelVideosResult
import com.dewijones92.totum.data.channel.fake.FakeChannelRepository
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.group.FakeSourceGroupStore
import com.dewijones92.totum.data.group.GroupFeed
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.di.GroupServices
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.actions.ActionResult
import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.channel.fake.FakeYouTubeChannel
import com.dewijones92.totum.innertube.feeds.FeedResult
import com.dewijones92.totum.innertube.feeds.FeedVideo
import com.dewijones92.totum.innertube.feeds.fake.FakeYouTubeFeeds
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.innertube.subscriptions.fake.FakeYouTubeSubscriptions
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.tell.AccountChange
import com.dewijones92.totum.video.AccountSubscriptions
import com.dewijones92.totum.video.ChannelAccountProgress
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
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
class ChannelAccountProgressTest {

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

    private fun video(id: String) = FeedVideo(
        videoId = id,
        title = "video $id",
        author = "A channel",
        durationSeconds = 60,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    private var clockMs = 0L
    private val asked = mutableListOf<String>()
    private val actions = FakeYouTubeActions()
    private val told = mutableListOf<Pair<AccountChange, String?>>()

    private fun viewModel(
        scope: CoroutineScope,
        source: MediaSource.VideoChannel,
        innerTube: FakeYouTubeChannel = FakeYouTubeChannel(),
        listing: ChannelRepository = FakeChannelRepository(),
        progress: suspend (ChannelAccountProgress.Ask) -> PageToken? = {
            asked += it.channel.title
            null
        },
    ): ChannelViewModel {
        val engine = FakeYtDlpEngine()
        val account = YouTubeAccount(
            FakeYouTubeAuth(),
            InMemoryTokenStore(OAuthTokens(AccessToken("at"), RefreshToken("rt"), expiresAtEpochSeconds = 3_600)),
            nowEpochSeconds = { 0 },
        )
        val queue = PlaybackQueue(
            FakePlaybackController(),
            VideoPlaybackLauncher(
                VideoResolver(engine, SkipSegmentSource { emptyList() }),
                FakePlaybackController(),
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope,
            InMemoryQueueStore(),
        )
        return ChannelViewModel(
            source = source,
            reader = ChannelViewModel.ChannelReader(innerTube, listing, progress),
            queue = queue,
            accountSubscriptions = AccountSubscriptions(
                FakeYouTubeSubscriptions(),
                actions,
                account,
                scope,
            ),
            downloads = FakeDownloadManager(),
            groups = GroupServices(FakeSourceGroupStore(emptyList()), GroupFeed { emptyList() }, { _, _ -> }),
            now = { clockMs },
            refusals = { change, name -> told += change to name },
        )
    }

    @Test
    fun `a Subscribe that YouTube does not take is told with the name of the channel`() = runTest(dispatcher) {
        val model = viewModel(backgroundScope, channel)
        testScheduler.advanceUntilIdle()
        actions.result = ActionResult.Failure("HTTP 500")

        model.toggleSubscribed()
        testScheduler.advanceUntilIdle()

        assertEquals(listOf<Pair<AccountChange, String?>>(AccountChange.SUBSCRIBE to "A channel"), told)
    }

    @Test
    fun `Subscribe on a channel reached by its handle goes to YouTube with its id`() = runTest(dispatcher) {
        val model = viewModel(backgroundScope, handleOnly)
        testScheduler.advanceUntilIdle()

        model.toggleSubscribed()
        testScheduler.advanceUntilIdle()

        assertTrue(actions.subscribeCalls.single().first.isYouTubeChannelId())
        assertEquals(emptyList<Pair<AccountChange, String?>>(), told)
    }

    @Test
    fun `Subscribe before the page of a handle is read waits for its id, and a second tap adds nothing`() =
        runTest(dispatcher) {
            val slow = object : ChannelRepository {
                override suspend fun fetchChannelVideos(channelUrl: HttpUrl): ChannelVideosResult {
                    delay(5_000)
                    return FakeChannelRepository().fetchChannelVideos(channelUrl)
                }
            }
            val model = viewModel(backgroundScope, handleOnly, listing = slow)
            backgroundScope.launch { model.uiState.collect { } }

            model.toggleSubscribed()
            model.toggleSubscribed()
            testScheduler.advanceTimeBy(1_000)
            assertTrue("the button says that it waits", model.uiState.value.subscribing)
            testScheduler.advanceUntilIdle()
            assertFalse(model.uiState.value.subscribing)

            assertTrue(actions.subscribeCalls.single().first.isYouTubeChannelId())
            assertEquals(emptyList<Pair<AccountChange, String?>>(), told)
        }

    @Test
    fun `opening a channel asks the account what it has watched there`() = runTest(dispatcher) {
        viewModel(backgroundScope, channel)
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("A channel"), asked)
    }

    @Test
    fun `a channel reached by handle is asked too`() = runTest(dispatcher) {
        viewModel(backgroundScope, handleOnly)
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("A handle"), asked)
    }

    @Test
    fun `a channel reached by handle is asked about under its resolved id`() = runTest(dispatcher) {
        val feeds = FakeYouTubeFeeds()
        viewModel(backgroundScope, handleOnly, progress = ChannelAccountProgress(feeds)::readPage)
        testScheduler.advanceUntilIdle()

        assertTrue(feeds.channelsBrowsed.single().isYouTubeChannelId())
    }

    @Test
    fun `the Shorts tab asks the account for the channel's Shorts when it is opened`() = runTest(dispatcher) {
        val feeds = FakeYouTubeFeeds()
        val model = viewModel(backgroundScope, channel, progress = ChannelAccountProgress(feeds)::readPage)
        testScheduler.advanceUntilIdle()
        assertEquals(emptyList<String>(), feeds.channelShortsBrowsed)

        model.selectTab(ChannelViewModel.Tab.SHORTS)
        testScheduler.advanceUntilIdle()

        assertEquals(listOf("UCaaaaaaaaaaaaaaaaaaaaaa"), feeds.channelShortsBrowsed)
        assertEquals(1, feeds.channelsBrowsed.size)
    }

    @Test
    fun `each later page asks the account for one more, and stops when the account has none`() = runTest(dispatcher) {
        val asks = mutableListOf<String?>()
        val answers = ArrayDeque(listOf(PageToken("second"), null))
        val innerTube = FakeYouTubeChannel(
            videos = listOf(video("a")),
            videosNext = PageToken("p2"),
            videoPages = mapOf(
                "p2" to Page(listOf(video("b")), PageToken("p3")),
                "p3" to Page(listOf(video("c")), null),
            ),
        )
        val model = viewModel(backgroundScope, channel, innerTube) { ask ->
            asks += ask.after?.value
            answers.removeFirst()
        }
        backgroundScope.launch { model.uiState.collect {} }
        testScheduler.advanceUntilIdle()

        model.loadMore()
        testScheduler.advanceUntilIdle()
        model.loadMore()
        testScheduler.advanceUntilIdle()

        assertEquals(3, model.uiState.value.videos.items.size)
        assertEquals(listOf(null, "second"), asks)
    }

    @Test
    fun `a page loaded before the account's first answer still gets its own`() = runTest(dispatcher) {
        val asks = mutableListOf<String?>()
        val firstAnswer = CompletableDeferred<PageToken?>()
        val innerTube = FakeYouTubeChannel(
            videos = listOf(video("a")),
            videosNext = PageToken("p2"),
            videoPages = mapOf("p2" to Page(listOf(video("b")), null)),
        )
        val model = viewModel(backgroundScope, channel, innerTube) { ask ->
            asks += ask.after?.value
            if (ask.after == null) firstAnswer.await() else null
        }
        backgroundScope.launch { model.uiState.collect {} }
        testScheduler.advanceUntilIdle()

        model.loadMore()
        testScheduler.advanceUntilIdle()
        assertEquals("the list does not wait for the account", 2, model.uiState.value.videos.items.size)
        assertEquals(listOf<String?>(null), asks)

        firstAnswer.complete(PageToken("second"))
        testScheduler.advanceUntilIdle()

        assertEquals(listOf(null, "second"), asks)
    }

    @Test
    fun `a later account page that fails is asked for again on the next page`() = runTest(dispatcher) {
        val feeds = FakeYouTubeFeeds()
        val id = "UCaaaaaaaaaaaaaaaaaaaaaa"
        feeds.channels[id] = FeedResult.Success(Page(emptyList(), PageToken("more")))
        feeds.pages["more"] = FeedResult.Failure("offline")
        val progress = ChannelAccountProgress(feeds)

        assertEquals(PageToken("more"), progress.readPage(ChannelAccountProgress.Ask(channel)))
        assertEquals(
            PageToken("more"),
            progress.readPage(ChannelAccountProgress.Ask(channel, after = PageToken("more"))),
        )
    }

    @Test
    fun `a fresh list is not asked about again but a stale one is`() = runTest(dispatcher) {
        val model = viewModel(backgroundScope, channel)
        testScheduler.advanceUntilIdle()

        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("A channel"), asked)

        clockMs += STALE_MS
        model.refreshOnEntry()
        testScheduler.advanceUntilIdle()
        assertEquals(listOf("A channel", "A channel"), asked)
    }

    @Test
    fun `an account read that fails loses only the marks`() = runTest(dispatcher) {
        val model = viewModel(backgroundScope, channel) { error("account unreachable") }
        backgroundScope.launch { model.uiState.collect {} }
        testScheduler.advanceUntilIdle()

        assertEquals(true, model.uiState.value.videos.loaded)
        assertEquals(false, model.uiState.value.videos.error)
    }

    private companion object {
        const val STALE_MS = 6 * 60_000L
    }
}
