package com.dewijones92.totum.ui.subscriptions

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.channel.ChannelLatestUploads
import com.dewijones92.totum.data.channel.CheckedChannel
import com.dewijones92.totum.data.channel.InMemoryChannelLatestStore
import com.dewijones92.totum.data.feed.FeedCache
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.RefreshReport
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.Subscription
import com.dewijones92.totum.operations.Operation
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.time.Instant
import kotlin.coroutines.EmptyCoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class AllSubscriptionsViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    @Before fun setMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After fun resetMainDispatcher() = Dispatchers.resetMain()

    private val show = MediaSource.PodcastFeed(
        SourceId("https://feeds.example.com/show.rss"),
        "The Show",
        HttpUrl.of("https://feeds.example.com/show.rss"),
    )
    private val channel = MediaSource.VideoChannel(
        SourceId("https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"),
        "A Channel",
        HttpUrl.of("https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"),
    )

    private fun item(id: String, sourceId: SourceId, at: String, sourceUrl: HttpUrl? = null) = MediaItem(
        id = MediaItemId(id),
        sourceId = sourceId,
        title = id,
        publishedAt = Instant.parse(at),
        duration = null,
        sourceUrl = sourceUrl,
    )

    private val keysRead = mutableListOf<String>()
    private fun cacheWith(videos: List<MediaItem>) = object : FeedCache {
        override suspend fun items(feedKey: String): List<MediaItem> {
            keysRead += feedKey
            return videos
        }

        override suspend fun save(feedKey: String, items: List<MediaItem>) = Unit
    }

    @Test
    fun `channels and shows are one list with the newest upload first`() = runTest(dispatcher) {
        val podcasts = FakePodcastRepository(
            initialSubscriptions = listOf(Subscription(show, Instant.EPOCH)),
            initialEpisodes = listOf(item("ep", show.id, "2026-09-20T00:00:00Z")),
        )
        val video = item("vid", SourceId("ytfeed:SUBSCRIPTIONS"), "2026-09-23T00:00:00Z", channel.channelUrl)
        val viewModel =
            AllSubscriptionsViewModel(
                podcasts,
                MutableStateFlow(listOf(channel)),
                cacheWith(listOf(video)),
                computation = dispatcher
            )
        backgroundScope.launch { viewModel.sources.collect {} }

        advanceUntilIdle()

        assertEquals(listOf("A Channel", "The Show"), viewModel.sources.value.orEmpty().map { it.source.title })
        assertEquals(listOf("vid", "ep"), viewModel.sources.value.orEmpty().map { it.latest?.id?.value })
        assertEquals("reads the feed the Videos tab caches", listOf("SUBSCRIPTIONS"), keysRead)
    }

    @Test
    fun `pulling to refresh the one list refreshes the shows as well as the channels`() = runTest(dispatcher) {
        var showsRefreshed = 0
        val podcasts = object : PodcastRepository by FakePodcastRepository() {
            override suspend fun refresh(): RefreshReport {
                showsRefreshed++
                return RefreshReport()
            }
        }
        val viewModel = AllSubscriptionsViewModel(
            podcasts,
            MutableStateFlow(listOf(channel)),
            cacheWith(emptyList()),
            channelUploads = ChannelLatestUploads(fetcher = {
                FetchResult.Failure("offline")
            }, store = InMemoryChannelLatestStore()),
            checkScope = backgroundScope,
            computation = dispatcher,
        )

        viewModel.refresh()
        advanceUntilIdle()

        assertEquals("a pull on a two-pillar list refreshed only YouTube", 1, showsRefreshed)
    }

    @Test
    fun `the channel check is on the progress strip with its count, and Cancel stops it`() = runTest(dispatcher) {
        val operations = Operations()
        val viewModel = AllSubscriptionsViewModel(
            FakePodcastRepository(),
            MutableStateFlow(listOf(channel)),
            cacheWith(emptyList()),
            channelUploads = ChannelLatestUploads(
                fetcher = { awaitCancellation() },
                store = InMemoryChannelLatestStore(),
                io = EmptyCoroutineContext,
            ),
            checkScope = backgroundScope,
            computation = dispatcher,
            operations = operations,
            checkWords = ChannelCheckWords("Checking channels") { done, all -> "$done of $all" },
        )

        viewModel.checkChannels()
        runCurrent()

        val shown = operations.running.value.single()
        assertEquals("Checking channels" to "0 of 1", shown.subject to shown.detail)
        assertEquals(0 to 1, shown.step to shown.steps)
        operations.cancel(shown.id)
        runCurrent()
        assertEquals(emptyList<Operation>(), operations.running.value)
        assertEquals("the check itself has stopped", null, viewModel.checking.value)
    }

    private class BackgroundCheck {
        val gate = CompletableDeferred<Unit>()
        val asked = mutableListOf<HttpUrl>()
        val operations = Operations()
        val uploads = ChannelLatestUploads(
            fetcher = { url ->
                asked += url
                gate.await()
                FetchResult.Failure("offline")
            },
            store = InMemoryChannelLatestStore(),
            concurrency = 1,
            io = EmptyCoroutineContext,
        )
    }

    private fun TestScope.listOpenedDuring(check: BackgroundCheck): AllSubscriptionsViewModel {
        backgroundScope.launch { check.uploads.refresh(listOf("UCone", "UCtwo")) }
        runCurrent()
        val viewModel = AllSubscriptionsViewModel(
            FakePodcastRepository(),
            MutableStateFlow(listOf(channel)),
            cacheWith(emptyList()),
            channelUploads = check.uploads,
            checkScope = backgroundScope,
            computation = dispatcher,
            operations = check.operations,
            checkWords = ChannelCheckWords("Checking channels") { done, all -> "$done of $all" },
        )
        viewModel.checkChannels()
        runCurrent()
        return viewModel
    }

    @Test
    fun `a check already running in the background is on the strip until it ends, once`() = runTest(dispatcher) {
        val check = BackgroundCheck()
        val viewModel = listOpenedDuring(check)
        viewModel.checkChannels(force = true)
        runCurrent()

        assertEquals("0 of 2", check.operations.running.value.single().detail)

        check.gate.complete(Unit)
        runCurrent()

        assertEquals(emptyList<Operation>(), check.operations.running.value)
        assertEquals(2, check.asked.size)
    }

    @Test
    fun `two checks asked for before the channels are known are one on the strip`() = runTest(dispatcher) {
        val check = BackgroundCheck()
        val channels = MutableStateFlow(emptyList<MediaSource.VideoChannel>())
        val viewModel = AllSubscriptionsViewModel(
            FakePodcastRepository(),
            channels,
            cacheWith(emptyList()),
            channelUploads = check.uploads,
            checkScope = backgroundScope,
            computation = dispatcher,
            operations = check.operations,
            checkWords = ChannelCheckWords("Checking channels") { done, all -> "$done of $all" },
        )
        viewModel.checkChannels()
        viewModel.checkChannels(force = true)
        runCurrent()
        assertEquals(emptyList<Operation>(), check.operations.running.value)

        channels.value = listOf(channel)
        runCurrent()

        assertEquals("0 of 1", check.operations.running.value.single().detail)
    }

    @Test
    fun `Cancel stops a check that was already running in the background`() = runTest(dispatcher) {
        val check = BackgroundCheck()
        val viewModel = listOpenedDuring(check)

        check.operations.cancel(check.operations.running.value.single().id)
        runCurrent()
        check.gate.complete(Unit)
        runCurrent()

        assertEquals("the second channel is never asked about", 1, check.asked.size)
        assertEquals(null, viewModel.checking.value)
        assertEquals(emptyList<Operation>(), check.operations.running.value)
    }

    @Test
    fun `reopening the list reads the cached feed again rather than keeping the first read`() = runTest(dispatcher) {
        val podcasts = FakePodcastRepository()
        val viewModel =
            AllSubscriptionsViewModel(
                podcasts,
                MutableStateFlow(listOf(channel)),
                cacheWith(emptyList()),
                computation = dispatcher
            )

        val first = launch { viewModel.sources.collect {} }
        advanceUntilIdle()
        first.cancel()
        advanceTimeBy(STOPPED_LONG_ENOUGH_MS)
        val second = launch { viewModel.sources.collect {} }
        advanceUntilIdle()
        second.cancel()

        assertEquals(listOf("SUBSCRIPTIONS", "SUBSCRIPTIONS"), keysRead)
    }

    @Test
    fun `a channel absent from the cached feed is ranked by the upload its own feed reported`() = runTest(dispatcher) {
        val quiet = MediaSource.VideoChannel(
            SourceId("https://www.youtube.com/channel/UCqqqqqqqqqqqqqqqqqqqqqq"),
            "Quiet Channel",
            HttpUrl.of("https://www.youtube.com/channel/UCqqqqqqqqqqqqqqqqqqqqqq"),
        )
        val store = InMemoryChannelLatestStore()
        store.put(
            listOf(
                CheckedChannel(
                    "UCqqqqqqqqqqqqqqqqqqqqqq",
                    item("rss-vid", quiet.id, "2026-09-24T09:00:00Z", quiet.channelUrl),
                    Instant.parse("2026-09-24T10:00:00Z"),
                ),
            ),
        )
        val uploads = ChannelLatestUploads(fetcher = { FetchResult.Failure("offline") }, store = store)
        val viewModel = AllSubscriptionsViewModel(
            FakePodcastRepository(),
            MutableStateFlow(listOf(channel, quiet)),
            cacheWith(emptyList()),
            channelUploads = uploads,
            computation = dispatcher,
        )
        val collecting = launch { viewModel.sources.collect {} }
        advanceUntilIdle()
        collecting.cancel()

        assertEquals(listOf("Quiet Channel", "A Channel"), viewModel.sources.value.orEmpty().map { it.source.title })
        assertEquals("rss-vid", viewModel.sources.value.orEmpty().first().latest?.id?.value)
    }

    @Test
    fun `signed out, the list is just the shows`() = runTest(dispatcher) {
        val podcasts = FakePodcastRepository(initialSubscriptions = listOf(Subscription(show, Instant.EPOCH)))
        val viewModel =
            AllSubscriptionsViewModel(
                podcasts,
                MutableStateFlow(emptyList()),
                cacheWith(emptyList()),
                computation = dispatcher
            )
        backgroundScope.launch { viewModel.sources.collect {} }

        advanceUntilIdle()

        assertEquals(listOf("The Show"), viewModel.sources.value.orEmpty().map { it.source.title })
    }

    private companion object {
        const val STOPPED_LONG_ENOUGH_MS = 10_000L
    }
}
