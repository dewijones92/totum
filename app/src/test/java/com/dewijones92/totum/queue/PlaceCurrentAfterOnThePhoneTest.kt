package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.QueueGroup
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
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceCurrentAfterOnThePhoneTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val launcher = VideoPlaybackLauncher(
        VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
        controller,
        FakeYouTubeWatchHistory(),
        InMemoryPlayHistoryStore(),
    )

    private fun queue() = PlaybackQueue(
        controller,
        launcher,
        CoroutineScope(dispatcher),
        InMemoryQueueStore(),
        clock = { 1_000L },
    )

    private fun podcast(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feeds.example.com/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun PlaybackQueue.ids() = state.value.entries.map { it.item.item.id.value }

    private fun PlaybackQueue.after(id: String) =
        placeCurrentAfter(MediaItemId(id), "this phone", "a test")

    private suspend fun PlaybackQueue.playing(id: String, vararg rest: String): PlaybackQueue {
        enqueueAll((listOf(id) + rest).map(::podcast))
        playNow(podcast(id))
        return this
    }

    @Test
    fun `the playing item moves to just after a row below it and keeps playing`() = runTest(dispatcher) {
        val q = queue().playing("b", "x", "a", "y")
        advanceUntilIdle()
        val playsBefore = controller.played.size

        val done = q.after("a")
        advanceUntilIdle()

        assertTrue(done.why, done.moved)
        assertEquals(listOf("x", "a", "b", "y"), q.ids())
        assertEquals("b", q.state.value.current?.item?.item?.id?.value)
        assertEquals(2, q.state.value.currentIndex)
        assertEquals(playsBefore, controller.played.size)
    }

    @Test
    fun `the playing item moves to just after a row above it`() = runTest(dispatcher) {
        val q = queue().playing("a", "x", "b", "y")
        q.jumpTo(2)
        advanceUntilIdle()
        assertEquals(2, q.state.value.currentIndex)

        val done = q.after("a")
        advanceUntilIdle()

        assertTrue(done.why, done.moved)
        assertEquals(listOf("a", "b", "x", "y"), q.ids())
        assertEquals(1, q.state.value.currentIndex)
    }

    @Test
    fun `the group the playing item left is split and the item keeps its group`() = runTest(dispatcher) {
        val album = QueueGroup("g", "Album")
        val q = queue()
        q.enqueueAll(listOf(podcast("g1"), podcast("g2"), podcast("g3")), album)
        q.enqueue(podcast("z"))
        q.playNow(podcast("g2"))
        advanceUntilIdle()

        q.after("z")
        advanceUntilIdle()

        assertEquals(listOf("g1", "g3", "z", "g2"), q.ids())
        assertEquals(listOf("g", "g", null, "g"), q.state.value.entries.map { it.group?.id })
    }

    @Test
    fun `asking to put the playing item after itself moves nothing and says why`() = runTest(dispatcher) {
        val q = queue().playing("a", "b")
        advanceUntilIdle()

        val done = q.after("a")
        advanceUntilIdle()

        assertFalse(done.moved)
        assertTrue(done.why, done.why.contains("playing item itself"))
        assertEquals(listOf("a", "b"), q.ids())
    }

    @Test
    fun `undo puts the order back, and is refused once the queue has changed`() = runTest(dispatcher) {
        val q = queue().playing("b", "x", "a", "y")
        advanceUntilIdle()
        val done = q.after("a")
        advanceUntilIdle()
        assertEquals(listOf("x", "a", "b", "y"), q.ids())

        assertTrue(q.undoSort(done.undo))
        advanceUntilIdle()
        assertEquals(listOf("b", "x", "a", "y"), q.ids())
        assertEquals(0, q.state.value.currentIndex)

        val again = q.after("a")
        advanceUntilIdle()
        q.enqueue(podcast("late"))
        advanceUntilIdle()
        assertFalse(q.undoSort(again.undo))
    }
}
