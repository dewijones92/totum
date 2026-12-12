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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayNextMovesWhatIsQueuedTest {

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

    private suspend fun PlaybackQueue.morning(): PlaybackQueue {
        enqueueAll((listOf("p") + (1..6).map { "q$it" }).map(::podcast))
        playNow(podcast("p"))
        return this
    }

    private fun TestScope.noticesOf(q: PlaybackQueue): List<QueueNotice> {
        val heard = mutableListOf<QueueNotice>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { q.notices.collect { heard += it } }
        return heard
    }

    @Test
    fun `the morning, play next on q4 then q2 then q6 when all are already queued, plays them in that order`() =
        runTest(dispatcher) {
            val q = queue().morning()
            advanceUntilIdle()

            q.playNext(podcast("q4"))
            q.playNext(podcast("q2"))
            q.playNext(podcast("q6"))
            advanceUntilIdle()

            assertEquals(listOf("p", "q4", "q2", "q6", "q1", "q3", "q5"), q.ids())
        }

    @Test
    fun `play next on a queued item that is already next makes it the end of the chain`() = runTest(dispatcher) {
        val q = queue().morning()
        advanceUntilIdle()

        q.playNext(podcast("q1"))
        q.playNext(podcast("q5"))
        advanceUntilIdle()

        assertEquals(listOf("p", "q1", "q5", "q2", "q3", "q4", "q6"), q.ids())
    }

    @Test
    fun `an item moved by play next is not queued twice and keeps its place count`() = runTest(dispatcher) {
        val q = queue().morning()
        advanceUntilIdle()

        q.playNext(podcast("q5"))
        advanceUntilIdle()

        assertEquals(7, q.state.value.entries.size)
        assertEquals(1, q.ids().count { it == "q5" })
        assertEquals(0, q.state.value.currentIndex)
    }

    @Test
    fun `play next on a queued item says where it moved from and to`() = runTest(dispatcher) {
        val q = queue().morning()
        advanceUntilIdle()
        val heard = noticesOf(q)

        assertTrue(q.playNext(podcast("q4")))
        advanceUntilIdle()

        val notice = heard.single() as QueueNotice.MovedNext
        assertEquals(5, notice.from)
        assertEquals(2, notice.to)
    }

    @Test
    fun `play next on a queued item that is already where it would go says so and still joins the chain`() =
        runTest(dispatcher) {
            val q = queue().morning()
            advanceUntilIdle()
            val heard = noticesOf(q)

            assertTrue(q.playNext(podcast("q1")))
            advanceUntilIdle()

            val notice = heard.single() as QueueNotice.MovedNext
            assertEquals(notice.from, notice.to)
            assertEquals(listOf("p", "q1", "q2", "q3", "q4", "q5", "q6"), q.ids())
        }

    @Test
    fun `play next on the playing item still moves nothing and says it is playing`() = runTest(dispatcher) {
        val q = queue().morning()
        advanceUntilIdle()
        val heard = noticesOf(q)

        assertTrue(!q.playNext(podcast("p")))
        advanceUntilIdle()

        val notice = heard.single() as QueueNotice.AlreadyQueued
        assertTrue(notice.playing)
        assertEquals(listOf("p", "q1", "q2", "q3", "q4", "q5", "q6"), q.ids())
    }

    @Test
    fun `a moved item keeps the group it was queued in`() = runTest(dispatcher) {
        val album = QueueGroup("g", "Album")
        val q = queue()
        q.enqueue(podcast("p"))
        q.enqueueAll(listOf(podcast("t1"), podcast("t2"), podcast("t3")), album)
        q.playNow(podcast("p"))
        advanceUntilIdle()

        q.playNext(podcast("t3"))
        advanceUntilIdle()

        assertEquals(listOf("p", "t3", "t1", "t2"), q.ids())
        assertEquals(album, q.state.value.entries[1].group)
    }

    @Test
    fun `once a different item is playing the chain starts again from the new playing item`() = runTest(dispatcher) {
        val q = queue().morning()
        advanceUntilIdle()
        q.playNext(podcast("q4"))
        q.playNext(podcast("q2"))
        advanceUntilIdle()

        q.playNow(podcast("q4"))
        advanceUntilIdle()
        q.playNext(podcast("q6"))
        advanceUntilIdle()

        assertEquals(listOf("p", "q4", "q6", "q2", "q1", "q3", "q5"), q.ids())
    }

    @Test
    fun `play next on an item above the playing one moves it down to just after the playing item`() =
        runTest(dispatcher) {
            val q = queue().morning()
            q.jumpTo(3)
            advanceUntilIdle()

            q.playNext(podcast("q1"))
            advanceUntilIdle()

            assertEquals("q3", q.state.value.current?.item?.item?.id?.value)
            assertEquals(listOf("p", "q2", "q3", "q1", "q4", "q5", "q6"), q.ids())
        }
}
