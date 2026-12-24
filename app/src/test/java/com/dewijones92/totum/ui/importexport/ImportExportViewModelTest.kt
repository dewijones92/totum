package com.dewijones92.totum.ui.importexport

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.channel.fake.FakeChannelRepository
import com.dewijones92.totum.data.importexport.OpmlExporter
import com.dewijones92.totum.data.importexport.SubscriptionImportParser
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.podcast.PodcastRepository
import com.dewijones92.totum.data.podcast.SubscribeResult
import com.dewijones92.totum.data.podcast.fake.FakePodcastRepository
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.importexport.ImportSummary
import com.dewijones92.totum.importexport.SubscriptionImporter
import com.dewijones92.totum.innertube.actions.fake.FakeYouTubeActions
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.subscriptions.fake.FakeYouTubeSubscriptions
import com.dewijones92.totum.operations.Operation
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.ui.importexport.ImportExportViewModel.State
import com.dewijones92.totum.video.AccountSubscriptions
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ImportExportViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val operations = Operations()
    private val slowAnswer = CompletableDeferred<Unit>()

    private val quick = FakePodcastRepository()
    private val podcasts = object : PodcastRepository by quick {
        override suspend fun subscribe(feedUrl: HttpUrl): SubscribeResult {
            if (feedUrl.value.contains("slow")) slowAnswer.await()
            return quick.subscribe(feedUrl)
        }
    }

    @Before
    fun setMainDispatcher() = Dispatchers.setMain(dispatcher)

    @After
    fun resetMainDispatcher() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): ImportExportViewModel {
        val account = YouTubeAccount(FakeYouTubeAuth(), InMemoryTokenStore(null), nowEpochSeconds = { 0 })
        val channels = AccountSubscriptions(FakeYouTubeSubscriptions(), FakeYouTubeActions(), account, backgroundScope)
        return ImportExportViewModel(
            backup = BackupService(
                subscriptions = InMemorySubscriptionStore(),
                playlists = InMemoryLocalPlaylistStore(),
                queueStore = InMemoryQueueStore(),
                progress = InMemoryPlaybackProgressStore(now = { 0 }),
                settings = object : BackupService.BackupSettings {
                    override fun export() = emptyMap<String, String>()
                    override fun restore(values: Map<String, String>) = Unit
                },
                appVersion = "test",
            ),
            messages = ImportExportViewModel.Messages(
                unreadable = "",
                tooNew = "",
                restored = { "" },
                importing = "Importing",
                importedOf = { done, all -> "$done of $all" },
            ),
            importer = SubscriptionImporter(
                SubscriptionImportParser(),
                OpmlExporter(),
                podcasts,
                channels,
                FakeChannelRepository(),
            ),
            signedIn = channels.signedIn,
            operations = operations,
            work = dispatcher,
        )
    }

    private fun opml(vararg names: String) = names.joinToString("", "<opml version=\"2.0\"><body>", "</body></opml>") {
        "<outline type=\"rss\" text=\"$it\" xmlUrl=\"https://feeds.example.com/$it.xml\"/>"
    }

    @Test
    fun `an import is on the progress strip with its count and ends in its summary`() = runTest(dispatcher) {
        val model = viewModel()

        model.import(opml("quick", "slow"))
        runCurrent()
        val shown = operations.running.value.single()
        assertEquals("Importing" to "1 of 2", shown.subject to shown.detail)
        assertEquals(1 to 2, shown.step to shown.steps)

        slowAnswer.complete(Unit)
        runCurrent()
        assertEquals(emptyList<Operation>(), operations.running.value)
        assertEquals(State.Imported(ImportSummary(podcastsAdded = 2)), model.state.value)
    }

    @Test
    fun `Cancel stops an import and says what was already added`() = runTest(dispatcher) {
        val model = viewModel()
        model.import(opml("quick", "slow", "never"))
        runCurrent()

        operations.cancel(operations.running.value.single().id)
        runCurrent()

        assertEquals(emptyList<Operation>(), operations.running.value)
        assertEquals(State.Imported(ImportSummary(podcastsAdded = 1), stopped = true), model.state.value)
        assertEquals(
            "the one already added is still followed, and nothing after it was",
            listOf("https://feeds.example.com/quick.xml"),
            podcasts.observeSubscriptions().first().map { it.source.id.value },
        )
    }

    @Test
    fun `a second file picked while one is importing is not started`() = runTest(dispatcher) {
        val model = viewModel()
        model.import(opml("quick", "slow"))
        runCurrent()

        model.import(opml("another"))
        runCurrent()

        assertEquals("1 of 2", operations.running.value.single().detail)
    }

    @Test
    fun `a file with no subscriptions in it says so`() = runTest(dispatcher) {
        val model = viewModel()

        model.import("just some prose, no urls at all")
        runCurrent()

        assertTrue(model.state.value is State.Failed)
        assertEquals(emptyList<Operation>(), operations.running.value)
    }
}
