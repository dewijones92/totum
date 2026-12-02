package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.QueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CompletableDeferred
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class ColdStartQueueLoadGuardTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val logged = mutableListOf<String>()
    private var previousSink: Diag.Sink? = null

    @Before
    fun captureLog() {
        previousSink = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "queue") logged += message }
    }

    @After
    fun restoreLog() {
        Diag.sink = previousSink ?: Diag.Sink { _, _, _, _ -> }
    }

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("shared"),
            title = "Title $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun snapshotOf(size: Int, cursor: Int): QueueSnapshot =
        QueueSnapshot((0 until size).map { QueueEntry(item("q$it")) }, currentIndex = cursor)

    private class ControllableQueueStore(initial: QueueSnapshot) : QueueStore {
        val loadGate = CompletableDeferred<QueueSnapshot>()
        var stored: QueueSnapshot = initial
        var saveCalls = 0
        var lastSaved: QueueSnapshot? = null

        override suspend fun load(): QueueSnapshot = loadGate.await()

        override suspend fun save(snapshot: QueueSnapshot) {
            saveCalls++
            lastSaved = snapshot
            stored = snapshot
        }
    }

    private fun TestScope.queueOn(
        store: QueueStore,
        operations: Operations? = null,
    ): Pair<PlaybackQueue, CoroutineScope> {
        val work = CoroutineScope(coroutineContext + SupervisorJob())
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
            operations = operations,
        )
        return queue to work
    }

    private fun PlaybackQueue.ids() = state.value.entries.map { it.item.item.id.value }

    @Test
    fun `playNow before load completes waits, shows starting, and lands after the loaded place`() =
        runTest(dispatcher) {
            val saved = snapshotOf(size = 100, cursor = 78)
            val store = ControllableQueueStore(saved)
            val (queue, work) = queueOn(store)

            val playJob = launch { queue.playNow(item("shared")) }
            runCurrent()

            assertEquals("must not overwrite the store while loading", 0, store.saveCalls)
            assertEquals(MediaItemId("shared"), queue.starting.value?.id)

            advanceTimeBy(1_500)
            store.loadGate.complete(saved)
            playJob.join()
            advanceUntilIdle()

            assertEquals(101, queue.state.value.entries.size)
            assertEquals(79, queue.ids().indexOf("shared"))
            assertEquals("q0", queue.ids().first())
            assertEquals("q99", queue.ids().last())
            assertEquals(101, store.stored.entries.size)
            assertTrue(
                logged.joinToString("\n"),
                logged.any { "dewidebug waited 1500ms for the queue to load before applying play-now shared" in it },
            )
            work.cancel()
        }

    @Test
    fun `enqueue, playNext and remove before load completes wait and apply on top of the loaded queue`() =
        runTest(dispatcher) {
            val saved = snapshotOf(size = 10, cursor = 2)
            val store = ControllableQueueStore(saved)
            val (queue, work) = queueOn(store)

            queue.enqueue(item("added"))
            queue.playNext(item("next"))
            queue.removeAt(0)
            runCurrent()

            assertEquals("must not overwrite the store while loading", 0, store.saveCalls)

            advanceTimeBy(800)
            store.loadGate.complete(saved)
            advanceUntilIdle()

            assertEquals(
                listOf("q1", "q2", "next", "q3", "q4", "q5", "q6", "q7", "q8", "q9", "added"),
                queue.ids(),
            )
            assertEquals(11, store.stored.entries.size)
            work.cancel()
        }

    @Test
    fun `playAll before load completes shows starting and lands after the loaded place`() = runTest(dispatcher) {
        val saved = snapshotOf(size = 10, cursor = 4)
        val store = ControllableQueueStore(saved)
        val (queue, work) = queueOn(store)

        queue.playAll(listOf(item("a1"), item("a2")), QueueGroup("g1", "Album"))
        runCurrent()

        assertEquals(MediaItemId("a1"), queue.starting.value?.id)
        assertEquals(0, store.saveCalls)

        advanceTimeBy(1_200)
        store.loadGate.complete(saved)
        advanceUntilIdle()

        assertEquals(
            listOf("q0", "q1", "q2", "q3", "q4", "a1", "a2", "q5", "q6", "q7", "q8", "q9"),
            queue.ids(),
        )
        assertEquals(12, store.stored.entries.size)
        work.cancel()
    }

    @Test
    fun `a failed load runs changes in memory and never overwrites the stored queue`() = runTest(dispatcher) {
        val saved = snapshotOf(size = 10, cursor = 4)
        val store = ControllableQueueStore(saved)
        val (queue, work) = queueOn(store)

        store.loadGate.completeExceptionally(IOException("disk read failed"))
        advanceUntilIdle()

        queue.playNow(item("shared"))
        queue.enqueue(item("extra"))
        advanceUntilIdle()

        assertEquals(listOf("shared", "extra"), queue.ids())
        assertEquals("shared", controller.state.value?.itemId?.value)
        assertEquals("must never save over the store after a failed load", 0, store.saveCalls)
        assertEquals(10, store.stored.entries.size)
        assertTrue(logged.joinToString("\n"), logged.any { "dewidebug" in it && "refused to save" in it })
        work.cancel()
    }

    @Test
    fun `a timed-out load applies in memory after the bound and never overwrites the stored queue`() =
        runTest(dispatcher) {
            val saved = snapshotOf(size = 10, cursor = 4)
            val store = ControllableQueueStore(saved)
            val (queue, work) = queueOn(store)

            val playJob = launch { queue.playNow(item("shared")) }
            runCurrent()
            assertEquals(0, store.saveCalls)

            advanceTimeBy(10_500)
            playJob.join()
            advanceUntilIdle()

            assertEquals(listOf("shared"), queue.ids())
            assertEquals("shared", controller.state.value?.itemId?.value)
            assertEquals(0, store.saveCalls)

            store.loadGate.complete(saved)
            advanceUntilIdle()
            queue.enqueue(item("later"))
            advanceUntilIdle()

            assertEquals("late load after divergence must not let partial state overwrite store", 0, store.saveCalls)
            assertEquals(10, store.stored.entries.size)
            assertTrue(logged.joinToString("\n"), logged.any { "dewidebug" in it && "refused to save" in it })
            work.cancel()
        }

    @Test
    fun `peek before load completes waits and keeps the loaded queue and place intact`() = runTest(dispatcher) {
        val saved = snapshotOf(size = 10, cursor = 3)
        val store = ControllableQueueStore(saved)
        val (queue, work) = queueOn(store)

        val peekJob = launch { queue.peek(item("one-off")) }
        runCurrent()
        assertEquals(0, store.saveCalls)
        assertEquals(MediaItemId("one-off"), queue.starting.value?.id)

        advanceTimeBy(600)
        store.loadGate.complete(saved)
        peekJob.join()
        advanceUntilIdle()

        assertEquals(10, queue.state.value.entries.size)
        assertEquals(MediaItemId("q3"), queue.state.value.anchor)
        assertEquals(10, store.stored.entries.size)
        work.cancel()
    }

    @Test
    fun `waiting for load tracks progress in operations and timeout announces a save-paused notice`() =
        runTest(dispatcher) {
            val saved = snapshotOf(size = 10, cursor = 4)
            val store = ControllableQueueStore(saved)
            val ops = Operations { testScheduler.currentTime }
            val (queue, work) = queueOn(store, operations = ops)
            val notices = mutableListOf<QueueNotice>()
            val collector = launch { queue.notices.toList(notices) }

            val playJob = launch { queue.playNow(item("shared")) }
            runCurrent()

            assertTrue(ops.running.value.any { it.key == QueueLoadGuard.OP_KEY })

            advanceTimeBy(10_500)
            playJob.join()
            runCurrent()

            assertTrue(ops.running.value.none { it.key == QueueLoadGuard.OP_KEY })
            assertTrue(
                notices.joinToString(),
                notices.any { it is QueueNotice.SavePaused && it.reason is QueueSavePausedReason.TimedOut },
            )
            collector.cancel()
            work.cancel()
        }

    @Test
    fun `failed load announces a save-paused notice with the failure reason`() = runTest(dispatcher) {
        val saved = snapshotOf(size = 10, cursor = 4)
        val store = ControllableQueueStore(saved)
        val (queue, work) = queueOn(store)
        val notices = mutableListOf<QueueNotice>()
        val collector = launch { queue.notices.toList(notices) }
        runCurrent()

        store.loadGate.completeExceptionally(IOException("sqlite corrupt"))
        advanceUntilIdle()

        val paused = notices.filterIsInstance<QueueNotice.SavePaused>().single()
        assertEquals(QueueSavePausedReason.LoadFailed("sqlite corrupt"), paused.reason)
        collector.cancel()
        work.cancel()
    }
}
