package com.dewijones92.totum.queue

import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.GroupDestination
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EveryEditOnThePhoneTest {
    private val dispatcher = StandardTestDispatcher()

    private fun TestScope.phoneQueue(): PlaybackQueue {
        val controller = FakePlaybackController()
        val launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        )
        val queue = PlaybackQueue(
            controller,
            launcher,
            CoroutineScope(dispatcher),
            InMemoryQueueStore(QueueEditCases.start),
        )
        advanceUntilIdle()
        return queue
    }

    private fun PlaybackQueue.ids() = state.value.entries.map { it.item.item.id.value }

    private fun PlaybackQueue.playing() = state.value.current?.item?.item?.id?.value

    @Test
    fun `every edit in the shared table leaves the phone's queue as it leaves a device's`() = runTest(dispatcher) {
        QueueEditCases.all.forEach { case ->
            val queue = phoneQueue()

            queue.edit(case.edit)
            advanceUntilIdle()

            assertEquals(case.name, case.order, queue.ids())
            assertEquals("${case.name}: playing", case.playing, queue.playing())
        }
    }

    @Test
    fun `a reorder is undone while nothing else has changed, and refused after that`() = runTest(dispatcher) {
        val queue = phoneQueue()
        val start = queue.state.value

        val moved = queue.edit(QueueEdit.MoveGroupTo("group:d", GroupDestination.TOP))
        assertTrue(moved.changed)
        assertTrue(moved.undo())
        assertEquals(start.entries, queue.state.value.entries)

        val again = queue.edit(QueueEdit.MoveGroupTo("group:d", GroupDestination.TOP))
        queue.edit(QueueEdit.Remove(listOf("e")))
        val now = queue.ids()
        assertFalse(again.undo())
        assertEquals(now, queue.ids())
    }

    @Test
    fun `one removed row goes back where it was, whatever has changed since`() = runTest(dispatcher) {
        val queue = phoneQueue()

        val removed = queue.edit(QueueEdit.Remove(listOf("d1")))
        queue.edit(QueueEdit.Remove(listOf("e")))

        assertTrue(removed.undo())
        assertEquals("a b1 b2 c d1 d2".split(' '), queue.ids())
        assertEquals("group:d", queue.state.value.entries.first { it.item.item.id.value == "d1" }.group?.id)
    }
}
