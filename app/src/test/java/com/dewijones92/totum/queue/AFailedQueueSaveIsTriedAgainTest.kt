package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.QueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AFailedQueueSaveIsTriedAgainTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val warned = mutableListOf<String>()
    private var previousSink: Diag.Sink? = null

    @Before
    fun captureLog() {
        previousSink = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "queue") warned += message }
    }

    @After
    fun restoreLog() {
        Diag.sink = previousSink ?: Diag.Sink { _, _, _, _ -> }
    }

    private class FullDisk(var failuresLeft: Int) : QueueStore {
        val written = mutableListOf<List<String>>()
        var tries = 0

        override suspend fun load(): QueueSnapshot = QueueSnapshot()

        override suspend fun save(snapshot: QueueSnapshot) {
            tries++
            if (failuresLeft-- > 0) throw IllegalStateException("database or disk is full")
            written += snapshot.entries.map { it.item.item.id.value }
        }
    }

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("show"),
            title = "Title $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun TestScope.queueOn(store: QueueStore): Pair<PlaybackQueue, CoroutineScope> {
        val asTheAppDoes = CoroutineExceptionHandler { _, _ -> }
        val work = CoroutineScope(coroutineContext + SupervisorJob() + asTheAppDoes)
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = work,
            store = store,
            clock = { testScheduler.currentTime },
        )
        return queue to work
    }

    @Test
    fun `a change made after a failed save is still saved`() = runTest(dispatcher) {
        val store = FullDisk(failuresLeft = 1)
        val (queue, work) = queueOn(store)
        runCurrent()

        queue.enqueue(item("a"))
        advanceUntilIdle()
        queue.enqueue(item("b"))
        advanceUntilIdle()

        assertEquals(listOf("a", "b"), store.written.last())
        work.cancel()
    }

    @Test
    fun `a retry writes the queue as it is then, never the older one that failed`() = runTest(dispatcher) {
        val store = FullDisk(failuresLeft = 2)
        val (queue, work) = queueOn(store)
        runCurrent()

        queue.enqueue(item("a"))
        runCurrent()
        queue.enqueue(item("b"))
        queue.enqueue(item("c"))
        advanceUntilIdle()

        assertEquals(listOf(listOf("a", "b", "c")), store.written)
        work.cancel()
    }

    @Test
    fun `it is said once however often it fails, and every failure is logged`() = runTest(dispatcher) {
        val store = FullDisk(failuresLeft = 6)
        val (queue, work) = queueOn(store)
        val notices = mutableListOf<QueueNotice>()
        val collector = launch { queue.notices.toList(notices) }
        runCurrent()

        queue.enqueue(item("a"))
        advanceTimeBy(QueueSaver.WAITS_MS.sum() + 3 * QueueSaver.WAITS_MS.last())
        runCurrent()

        assertEquals(
            listOf(QueueNotice.SavePaused(QueueSavePausedReason.SaveFailed("database or disk is full"))),
            notices.filterIsInstance<QueueNotice.SavePaused>(),
        )
        assertEquals(6, warned.count { "the queue could not be saved (failure" in it })
        assertEquals(listOf(listOf("a")), store.written)
        collector.cancel()
        work.cancel()
    }
}
