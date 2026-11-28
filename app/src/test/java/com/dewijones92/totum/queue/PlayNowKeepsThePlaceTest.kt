package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.NextStack
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Report 20261128T071845 (v0.1.986): the queue sat at about #78, seven shared videos were played one
 * after another, and all seven landed at the head of the queue instead of behind the place, pushing
 * the debate Dewi had queued next ~84 entries away from "now". Every path that can lose the place is
 * pinned here against the real queue, with a place restored from a store the way a restart does.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class PlayNowKeepsThePlaceTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private var nowMs = 1_000L
    private var offline = false
    private val logged = mutableListOf<String>()
    private var previousSink: Diag.Sink? = null

    @Before
    fun captureTheLog() {
        previousSink = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "queue") logged += message }
    }

    @After
    fun restoreTheLog() {
        Diag.sink = previousSink ?: Diag.Sink { _, _, _, _ -> }
    }

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("shared"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun saved(size: Int = 100, cursor: Int = 78) = InMemoryQueueStore(
        QueueSnapshot((0 until size).map { QueueEntry(item("q$it")) }, currentIndex = cursor),
    )

    private fun TestScope.queueOn(store: InMemoryQueueStore): Pair<PlaybackQueue, CoroutineScope> {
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
            clock = { nowMs },
            offline = { offline },
        )
        return queue to work
    }

    private fun PlaybackQueue.ids() = state.value.entries.map { it.item.item.id.value }

    private suspend fun TestScope.shareAndWait(queue: PlaybackQueue, id: String) {
        nowMs += 20_000
        queue.playNow(item(id))
        advanceUntilIdle()
    }

    @Test
    fun `seven plays at place 78 each land right behind the one before, with the play-next chain restored`() =
        runTest(dispatcher) {
            val (queue, work) = queueOn(saved())
            advanceUntilIdle()
            queue.restoreNextStack(NextStack(MediaItemId("q85"), MediaItemId("a debate no longer playing")))

            (1..7).forEach { shareAndWait(queue, "s$it") }

            assertEquals(
                (0..78).map { "q$it" } + (1..7).map { "s$it" } + (79 until 100).map { "q$it" },
                queue.ids(),
            )
            assertEquals(85, queue.state.value.currentIndex)
            work.cancel()
        }

    @Test
    fun `plays after a restart go behind the place the last session left, not to the head`() = runTest(dispatcher) {
        val store = saved()
        val (first, firstWork) = queueOn(store)
        advanceUntilIdle()
        (1..3).forEach { shareAndWait(first, "s$it") }
        firstWork.cancel()

        val (second, secondWork) = queueOn(store)
        advanceUntilIdle()
        (4..7).forEach { shareAndWait(second, "s$it") }

        assertEquals(
            (0..78).map { "q$it" } + (1..7).map { "s$it" } + (79 until 100).map { "q$it" },
            second.ids(),
        )
        secondWork.cancel()
    }

    @Test
    fun `a restart that finds nothing playing and a remembered place plays behind that place`() = runTest(dispatcher) {
        val (queue, work) = queueOn(saved(cursor = -1))
        advanceUntilIdle()
        queue.restorePlace(MediaItemId("q78"))

        shareAndWait(queue, "s1")

        assertEquals(79, queue.ids().indexOf("s1"))
        work.cancel()
    }

    @Test
    fun `sharing the video that is already playing again keeps it where it is, not at the head`() =
        runTest(dispatcher) {
            val (queue, work) = queueOn(saved())
            advanceUntilIdle()
            shareAndWait(queue, "s1")

            shareAndWait(queue, "s1")
            shareAndWait(queue, "s2")

            assertEquals(79, queue.ids().indexOf("s1"))
            assertEquals(80, queue.ids().indexOf("s2"))
            assertEquals("q0", queue.ids().first())
            assertEquals(100 + 2, queue.ids().size)
            work.cancel()
        }

    @Test
    fun `an advance that is refused from a peek hands the queue back with its place`() = runTest(dispatcher) {
        val (queue, work) = queueOn(saved())
        advanceUntilIdle()
        queue.peek(item("peeked"))
        advanceUntilIdle()
        assertEquals(MediaItemId("q78"), queue.state.value.anchor)

        offline = true
        queue.playNextInQueue()
        advanceUntilIdle()
        offline = false

        assertEquals(MediaItemId("q78"), queue.state.value.anchor)
        shareAndWait(queue, "s1")
        assertEquals(79, queue.ids().indexOf("s1"))
        work.cancel()
    }

    @Test
    fun `every play says where it landed, which place it used and why, in one line`() = runTest(dispatcher) {
        val (queue, work) = queueOn(saved())
        advanceUntilIdle()
        logged.clear()

        shareAndWait(queue, "s1")

        val lines = logged.filter { it.startsWith("dewidebug placed play-now") }
        assertEquals(logged.joinToString("\n"), 1, lines.size)
        assertTrue(lines.single(), "at #79 of 101" in lines.single())
        assertTrue(lines.single(), "the playing item at #78" in lines.single())
        work.cancel()
    }

    @Test
    fun `a play with no place to go behind says it went to the head, and why`() = runTest(dispatcher) {
        val (queue, work) = queueOn(saved(cursor = -1))
        advanceUntilIdle()
        logged.clear()

        shareAndWait(queue, "s1")

        val line = logged.single { it.startsWith("dewidebug placed play-now") }
        assertTrue(line, "at #0 of 101" in line)
        assertTrue(line, "no item is playing and no place is remembered" in line)
        work.cancel()
    }

    @Test
    fun `a remembered place that is no longer queued is named as lost, not silently treated as the head`() =
        runTest(dispatcher) {
            val (queue, work) = queueOn(saved(cursor = -1))
            advanceUntilIdle()
            queue.restorePlace(MediaItemId("long gone"))
            logged.clear()

            shareAndWait(queue, "s1")

            val line = logged.single { it.startsWith("dewidebug placed play-now") }
            assertTrue(line, "the remembered place long gone is no longer queued" in line)
            work.cancel()
        }
}
