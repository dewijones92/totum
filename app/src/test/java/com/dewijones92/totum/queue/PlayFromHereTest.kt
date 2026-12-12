package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.settings.InMemoryAppPreferences
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlayFromHereTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val group = QueueGroup("list", "A list")
    private val list = listOf("a", "b", "c", "d").map(::podcast)

    private fun queue() = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        scope = CoroutineScope(dispatcher),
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

    private fun PlaybackQueue.place(placement: PlayPlacement, from: String, keepsAbove: Boolean = true) =
        placeFromHere(placement, RunFromRow(list, MediaItemId(from), group, keepsAbove), "test")

    private fun PlaybackQueue.ids() = state.value.entries.map { it.item.item.id.value }

    private fun PlaybackQueue.playing() = state.value.current?.item?.item?.id?.value

    private suspend fun PlaybackQueue.startedWith(playing: String, vararg rest: String): PlaybackQueue {
        playNow(podcast(playing))
        rest.forEach { enqueue(podcast(it)) }
        return this
    }

    @Test
    fun `now keeps the whole list and plays the tapped row, as the tap always did`() = runTest(dispatcher) {
        val q = queue().startedWith("old", "x")
        advanceUntilIdle()

        q.place(PlayPlacement.NOW, "c")
        advanceUntilIdle()

        assertEquals("c", q.playing())
        assertEquals(listOf("old", "a", "b", "c", "d", "x"), q.ids())
    }

    @Test
    fun `now from a list that never kept the rows above queues only from the tapped row`() = runTest(dispatcher) {
        val q = queue().startedWith("old", "x")
        advanceUntilIdle()

        q.place(PlayPlacement.NOW, "c", keepsAbove = false)
        advanceUntilIdle()

        assertEquals("c", q.playing())
        assertEquals(listOf("old", "c", "d", "x"), q.ids())
    }

    @Test
    fun `after this one queues the tapped row and the rest straight behind what is playing`() = runTest(dispatcher) {
        val q = queue().startedWith("now", "x")
        advanceUntilIdle()

        q.place(PlayPlacement.AFTER_CURRENT, "c")
        advanceUntilIdle()

        assertEquals("now", q.playing())
        assertEquals(listOf("now", "c", "d", "x"), q.ids())
        assertEquals(setOf("list"), q.state.value.entries.mapNotNull { it.group?.id }.toSet())
    }

    @Test
    fun `end of queue puts the tapped row and the rest behind everything`() = runTest(dispatcher) {
        val q = queue().startedWith("now", "x")
        advanceUntilIdle()

        q.place(PlayPlacement.END, "b")
        advanceUntilIdle()

        assertEquals("now", q.playing())
        assertEquals(listOf("now", "x", "b", "c", "d"), q.ids())
    }

    @Test
    fun `a row nobody can find queues the whole list rather than nothing`() = runTest(dispatcher) {
        val q = queue().startedWith("now")
        advanceUntilIdle()

        q.place(PlayPlacement.END, "gone")
        advanceUntilIdle()

        assertEquals(listOf("now", "a", "b", "c", "d"), q.ids())
    }

    @Test
    fun `with no chooser the tap plays now as it always did`() = runTest(dispatcher) {
        val q = queue().startedWith("old")
        advanceUntilIdle()

        q.playFromHere(null, "t", "A list", RunFromRow(list, MediaItemId("b"), group))
        advanceUntilIdle()

        assertEquals("b", q.playing())
    }

    @Test
    fun `the chooser is asked with the count from the tapped row and nothing moves until it is answered`() =
        runTest(UnconfinedTestDispatcher()) {
            val chooser = PlacementChooser(InMemoryAppPreferences())
            val shown = mutableListOf<PlacementChooser.Ask>()
            val collecting = launch { chooser.asks.toList(shown) }
            val q = PlaybackQueue(
                controller = controller,
                launcher = VideoPlaybackLauncher(
                    VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                    controller,
                    FakeYouTubeWatchHistory(),
                    InMemoryPlayHistoryStore(),
                ),
                scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler)),
            )
            q.playNow(podcast("now"))

            q.playFromHere(chooser, "a list row", "A list", RunFromRow(list, MediaItemId("b"), group))

            assertEquals(1, shown.size)
            assertEquals("a list row", shown.single().entryPoint)
            assertEquals(3, shown.single().count)
            assertEquals(listOf("now"), q.ids())

            chooser.choose(shown.single(), PlayPlacement.AFTER_CURRENT)

            assertTrue(q.ids().toString(), q.ids() == listOf("now", "b", "c", "d"))
            collecting.cancel()
        }
}
