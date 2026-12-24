package com.dewijones92.totum.ui.queue

import androidx.compose.runtime.mutableStateOf
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.queue.edit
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PutInOrderOnThePhoneTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun TestScope.queueOf(vararg ids: String): Pair<PlaybackQueue, CoroutineScope> {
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
        )
        queue.playAll(ids.map(::item))
        return queue to work
    }

    private fun PlaybackQueue.ids() = state.value.entries.map { it.item.item.id.value }

    private fun picks() = OrderPicks("this phone", mutableStateOf(null))

    private fun OrderPicks.tap(vararg ids: String) = ids.forEach(::toggle)

    @Test
    fun `tapping rows numbers them 1, 2, 3 in the order tapped`() {
        val picks = picks().apply { begin(emptyList(), "test") }

        picks.tap("c", "a", "b")

        assertEquals(1, picks.numberOf("c"))
        assertEquals(2, picks.numberOf("a"))
        assertEquals(3, picks.numberOf("b"))
        assertNull(picks.numberOf("d"))
    }

    @Test
    fun `tapping a numbered row takes its number away and the later numbers move down`() {
        val picks = picks().apply { begin(emptyList(), "test") }
        picks.tap("c", "a", "b")

        picks.toggle("c")

        assertNull(picks.numberOf("c"))
        assertEquals(1, picks.numberOf("a"))
        assertEquals(2, picks.numberOf("b"))
        picks.toggle("c")
        assertEquals(3, picks.numberOf("c"))
    }

    @Test
    fun `put in order from here starts with that row as number 1`() {
        val picks = picks().apply { begin(listOf("x"), "the row's menu") }

        assertTrue(picks.active)
        assertEquals(1, picks.numberOf("x"))
    }

    @Test
    fun `Clear takes every number away and stays in the mode`() {
        val picks = picks().apply { begin(emptyList(), "test") }
        picks.tap("a", "b")

        picks.clear()

        assertTrue(picks.active)
        assertTrue(picks.ids.isEmpty())
    }

    @Test
    fun `Done puts the numbered rows after the playing item in number order`() = runTest(dispatcher) {
        val (queue, work) = queueOf("now", "a", "b", "c", "d")
        advanceUntilIdle()
        val picks = picks().apply { begin(emptyList(), "test") }
        picks.tap("d", "b", "c")

        val done = picks.done { queue.edit(it) }
        advanceUntilIdle()

        assertEquals(listOf("now", "d", "b", "c", "a"), queue.ids())
        assertEquals(QueueEdit.InOrder(listOf("d", "b", "c")), done?.edit)
        assertFalse("Done leaves the mode", picks.active)
        assertEquals("now", queue.state.value.current?.item?.item?.id?.value)
        work.cancel()
    }

    @Test
    fun `Cancel leaves the queue alone and leaves the mode`() = runTest(dispatcher) {
        val (queue, work) = queueOf("now", "a", "b", "c")
        advanceUntilIdle()
        val before = queue.state.value
        val picks = picks().apply { begin(emptyList(), "test") }
        picks.tap("c", "a")

        picks.cancel("test")

        assertFalse(picks.active)
        assertEquals(before, queue.state.value)
        work.cancel()
    }

    @Test
    fun `Done with nothing numbered changes nothing and leaves the mode`() = runTest(dispatcher) {
        val (queue, work) = queueOf("now", "a", "b")
        advanceUntilIdle()
        val before = queue.state.value
        val picks = picks().apply { begin(emptyList(), "test") }

        assertNull(picks.done { queue.edit(it) })

        assertFalse(picks.active)
        assertEquals(before, queue.state.value)
        work.cancel()
    }

    @Test
    fun `Undo puts the exact previous order back, and is refused once the queue has moved on`() =
        runTest(dispatcher) {
            val (queue, work) = queueOf("now", "a", "b", "c", "d")
            advanceUntilIdle()
            val picks = picks().apply { begin(emptyList(), "test") }
            picks.tap("d", "b")
            val done = picks.done { queue.edit(it) }!!
            assertEquals(listOf("now", "d", "b", "a", "c"), queue.ids())

            assertTrue(done.undo())
            assertEquals(listOf("now", "a", "b", "c", "d"), queue.ids())

            picks.begin(emptyList(), "test")
            picks.tap("c")
            val second = picks.done { queue.edit(it) }!!
            queue.enqueue(item("late"))
            assertFalse(second.undo())
            work.cancel()
        }

    @Test
    fun `a numbered row that leaves the queue loses its number and the rest close up`() {
        val picks = picks().apply { begin(emptyList(), "test") }
        picks.tap("a", "gone", "b")

        picks.retainOnly(setOf("a", "b", "c"))

        assertEquals(listOf("a", "b"), picks.ids)
        assertEquals(2, picks.numberOf("b"))
    }
}
