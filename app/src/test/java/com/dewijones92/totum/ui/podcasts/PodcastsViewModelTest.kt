package com.dewijones92.totum.ui.podcasts

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.SubscribeResult
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.operations.Operation
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.ui.common.MediaSort
import com.dewijones92.totum.ui.podcasts.PodcastsViewModel.Subscribing
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PodcastsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val downloads = FakeDownloadManager()
    private lateinit var viewModel: PodcastsViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        viewModel = viewModelOver(FakePodcastRepository())
    }

    private fun viewModelOver(repository: PodcastRepository, operations: Operations? = null): PodcastsViewModel {
        val controller = FakePlaybackController()
        val launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        )
        return PodcastsViewModel(
            repository,
            controller,
            downloads,
            PlaybackQueue(controller, launcher, CoroutineScope(dispatcher)),
            operations,
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `invalid url is rejected without touching the repository`() = runTest(dispatcher) {
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.subscribe("not a url")
        advanceUntilIdle()

        assertEquals(Subscribing.Error.InvalidUrl, viewModel.uiState.value.subscribing)
        assertEquals(0, viewModel.uiState.value.subscriptions.size)
    }

    @Test
    fun `successful subscribe lands in Done with the new subscription visible`() = runTest(dispatcher) {
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.subscribe("https://podcast.example.com/feed.xml")
        advanceUntilIdle()

        assertEquals(Subscribing.Done, viewModel.uiState.value.subscribing)
        assertEquals(1, viewModel.uiState.value.subscriptions.size)
        assertEquals(1, viewModel.uiState.value.episodes.size)
    }

    @Test
    fun `subscribing to the same feed twice surfaces AlreadySubscribed`() = runTest(dispatcher) {
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.subscribe("https://podcast.example.com/feed.xml")
        advanceUntilIdle()
        viewModel.subscribe("https://podcast.example.com/feed.xml")
        advanceUntilIdle()

        assertEquals(Subscribing.Error.AlreadySubscribed, viewModel.uiState.value.subscribing)
    }

    @Test
    fun `a download's progress reaches the page without sorting every episode again`() = runTest(dispatcher) {
        backgroundScope.launch { viewModel.uiState.collect {} }
        viewModel.subscribe("https://podcast.example.com/feed.xml")
        viewModel.setSort(MediaSort.TITLE)
        advanceUntilIdle()
        val before = viewModel.uiState.value

        repeat(5) { tick ->
            downloads.setDownloading(MediaItemId("another"), tick * 10L, 100)
            advanceUntilIdle()
        }

        val after = viewModel.uiState.value
        assertEquals(1, after.episodes.size)
        assertEquals(MediaSort.TITLE, after.sort)
        assertEquals(1, after.downloadStates.size)
        assertSame("the episodes were sorted again", before.episodes, after.episodes)
    }

    @Test
    fun `resetSubscribing returns the dialog state to Idle`() = runTest(dispatcher) {
        backgroundScope.launch { viewModel.uiState.collect {} }

        viewModel.subscribe("not a url")
        advanceUntilIdle()
        viewModel.resetSubscribing()
        advanceUntilIdle()

        assertEquals(Subscribing.Idle, viewModel.uiState.value.subscribing)
    }

    @Test
    fun `following a show from its page is on the progress strip, and Cancel ends it`() = runTest(dispatcher) {
        val operations = Operations()
        val slow = object : PodcastRepository by FakePodcastRepository() {
            override suspend fun subscribe(feedUrl: HttpUrl): SubscribeResult = awaitCancellation()
        }
        val said = mutableListOf<Subscribing>()

        viewModelOver(slow, operations)
            .subscribe("https://podcast.example.com/feed.xml", shownAs = "Subscribing to A show") { said += it }
        advanceUntilIdle()
        val shown = operations.running.value.single()
        assertEquals("Subscribing to A show", shown.subject)
        operations.cancel(shown.id)
        advanceUntilIdle()

        assertEquals(emptyList<Operation>(), operations.running.value)
        assertEquals(listOf(Subscribing.InProgress, Subscribing.Idle), said)
    }
}
