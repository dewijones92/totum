package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.LocalCopy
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
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ARefusedPeekKeepsThePlayingItemTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val onDisk = mutableMapOf<MediaItemId, LocalCopy>()
    private val logged = mutableListOf<String>()

    private var previousSink: Diag.Sink? = null

    @Before
    fun capture() {
        previousSink = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "queue") logged += message }
    }

    @After
    fun release() {
        Diag.sink = previousSink ?: Diag.Sink { _, _, _, _ -> }
    }

    private fun queue() = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        scope = CoroutineScope(dispatcher),
        offline = { true },
        localCopy = { id -> onDisk[id] },
    )

    private fun video(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("youtube"),
            title = "video $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
        ),
        handle = PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    )

    private fun downloaded(id: String) = video(id).also {
        onDisk[it.item.id] = LocalCopy("/sdcard/$id.m4a", audioOnly = true)
    }

    @Test
    fun `a refused peek leaves the playing queue item current`() = runTest(dispatcher) {
        val queue = queue()
        val first = downloaded("first")
        val playing = downloaded("playing")
        queue.enqueue(first)
        queue.enqueue(playing)
        queue.enqueue(downloaded("third"))
        queue.jumpTo(1)
        advanceUntilIdle()
        assertEquals(1, queue.state.value.currentIndex)
        assertEquals(MediaItemId("playing"), queue.nowPlaying.value?.item?.id)

        val started = queue.peek(video("stream-only"))
        advanceUntilIdle()

        assertFalse(started)
        assertEquals(
            "the refused peek took the queue off the playing item",
            1,
            queue.state.value.currentIndex,
        )
        assertEquals(null, queue.state.value.anchor)
        assertEquals(MediaItemId("playing"), queue.nowPlaying.value?.item?.id)
    }

    @Test
    fun `a refused peek says it put the playing item back, and why`() = runTest(dispatcher) {
        val queue = queue()
        val playing = downloaded("playing")
        queue.enqueue(playing)
        queue.jumpTo(0)
        advanceUntilIdle()
        logged.clear()

        queue.peek(video("stream-only"))
        advanceUntilIdle()

        val line = logged.single { it.startsWith("dewidebug refused peek") }
        assertTrue(line, "stream-only" in line)
        assertTrue(line, "playing" in line)
    }

    @Test
    fun `a refused peek during an earlier peek keeps that peek and the place it left`() = runTest(dispatcher) {
        val queue = queue()
        val playing = downloaded("playing")
        queue.enqueue(playing)
        queue.enqueue(downloaded("after"))
        queue.jumpTo(0)
        advanceUntilIdle()
        val firstPeek = downloaded("first-peek")
        assertTrue(queue.peek(firstPeek))
        advanceUntilIdle()
        assertEquals(MediaItemId("playing"), queue.state.value.anchor)

        queue.peek(video("stream-only"))
        advanceUntilIdle()

        assertEquals(-1, queue.state.value.currentIndex)
        assertEquals(MediaItemId("playing"), queue.state.value.anchor)
        assertEquals(MediaItemId("first-peek"), queue.nowPlaying.value?.item?.id)
    }

    @Test
    fun `a refused peek leaves the queue as it was, so the next item still follows the playing one`() =
        runTest(dispatcher) {
            val queue = queue()
            queue.enqueue(downloaded("playing"))
            queue.enqueue(downloaded("after"))
            queue.jumpTo(0)
            advanceUntilIdle()
            val before = queue.state.value.entries.map { it.item.item.id }

            queue.peek(video("stream-only"))
            advanceUntilIdle()

            assertEquals(before, queue.state.value.entries.map { it.item.item.id })
            assertEquals(listOf(MediaItemId("after")), queue.state.value.upNext.map { it.item.item.id })
        }
}
