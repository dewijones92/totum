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
import com.dewijones92.totum.domain.MediaKind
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
import com.dewijones92.totum.innertube.subscriptions.fake.FakeYouTubeSubscriptions
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.WatchFacts
import com.dewijones92.totum.ui.common.mediaItemFacts
import com.dewijones92.totum.video.AccountSubscriptions
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

@OptIn(ExperimentalCoroutinesApi::class)
class ChannelShortsFactsTest {

    private val dispatcher = StandardTestDispatcher()

    @Before
    fun setMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    private val channel = MediaSource.VideoChannel(
        SourceId("chan"),
        "Example Channel",
        HttpUrl.of("https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa"),
    )

    @Test
    fun `channel Shorts tab enriches missing publish dates and view counts for row facts`() = runTest(dispatcher) {
        val shortVideo = FeedVideo(
            videoId = "short000001",
            title = "Short clip",
            author = null,
            durationSeconds = null,
            thumbnailUrl = null,
            watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=short000001"),
            kind = FeedVideo.Kind.SHORT,
            publishedText = null,
            viewsText = null,
        )
        val innerTube = object : YouTubeChannel {
            override suspend fun videos(channelId: String, after: PageToken?) = ChannelVideos.Success(Page.empty())
            override suspend fun shorts(channelId: String, after: PageToken?) =
                ChannelVideos.Success(Page.last(listOf(shortVideo)))
            override suspend fun streams(channelId: String, after: PageToken?) = ChannelVideos.Success(Page.empty())
            override suspend fun playlists(channelId: String, after: PageToken?) =
                ChannelPlaylists.Success(Page.empty())
            override suspend fun search(channelId: String, query: String, after: PageToken?) =
                ChannelVideos.Success(Page.empty())
        }
        val day = Instant.parse("2026-12-20T12:00:00Z")
        val account = YouTubeAccount(
            FakeYouTubeAuth(),
            InMemoryTokenStore(OAuthTokens(AccessToken("a"), RefreshToken("r"), expiresAtEpochSeconds = 3_600)),
            nowEpochSeconds = { 0 },
        )
        val playback = FakePlaybackController()
        val launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            playback,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        )
        val model = ChannelViewModel(
            source = channel,
            reader = ChannelViewModel.ChannelReader(
                innerTube = innerTube,
                fallback = ChannelRepository { ChannelVideosResult.Failure.Network("unused") },
                accountProgress = { null },
                watchFacts = { id ->
                    if (id.value == "short000001") WatchFacts(publishedAt = day, viewsText = "18K views") else null
                },
            ),
            queue = PlaybackQueue(playback, launcher, backgroundScope, InMemoryQueueStore()),
            accountSubscriptions = AccountSubscriptions(
                FakeYouTubeSubscriptions(),
                FakeYouTubeActions(),
                account,
                backgroundScope,
            ),
            downloads = FakeDownloadManager(),
            groups = GroupServices(FakeSourceGroupStore(emptyList()), GroupFeed { emptyList() }, { _, _ -> }),
        )
        val collector = backgroundScope.launch { model.uiState.collect {} }

        model.selectTab(ChannelViewModel.Tab.SHORTS)
        testScheduler.advanceUntilIdle()

        val item = model.uiState.value.shorts.items.single()
        assertEquals("18K views", item.viewsText)
        assertEquals(day, item.publishedAt)
        val facts = mediaItemFacts(item, MediaKind.VIDEO, now = Instant.parse("2026-12-22T12:00:00Z"))
        assertTrue("expected view count in $facts", facts.any { it.contains("18K views") })
        assertTrue("expected publish date in $facts", facts.any { it.contains("2 days ago") })
        collector.cancel()
    }
}
