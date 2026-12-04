package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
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
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A rescue that is still waiting on a bad link must not take playback back to an item the person has left.
 *
 * Reports 20261203T212039 and 20261203T212046 (0.1.1026, a train with almost no signal): video B stalled at
 * 3s with nothing buffered and was rescued twice, and the re-extraction for it hung for ten minutes. At
 * 19:00 he went back to video A and watched it for 31 minutes. At 19:07 the hung rescue finally came back,
 * replayed B, and A ended with `reason=replaced`. The same thing happened to video C 5 minutes after a
 * torrent item's rescue (`advance torrent:… stall replay=true`).
 *
 * The queue already refused to start a route that something newer had overtaken, but only inside the window
 * after `becameCurrent`. A rescue spends its slow time BEFORE that, in the refresh, so none of that guard
 * applied to it.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AStaleRescueDoesNotReplayAnItemYouLeftTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val refreshCalls = mutableListOf<String>()
    private var hungRefresh: CompletableDeferred<Unit>? = null
    private var refreshIgnoresCancel = false

    private fun queue() = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        scope = CoroutineScope(dispatcher),
        refresh = { item ->
            refreshCalls += item.item.id.value
            val hung = hungRefresh
            if (hung != null && refreshIgnoresCancel) withContext(NonCancellable) { hung.await() } else hung?.await()
        },
    )

    private fun episode(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = "Episode $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        handle = PlayHandle.Podcast(audioUrl = HttpUrl.of("https://feed.test/$id.mp3")),
    )

    @Test
    fun `a rescue for B does not replay B after the person went back to A`() = runTest(dispatcher) {
        val queue = queue()
        queue.playAll(listOf(episode("B")))
        advanceUntilIdle()
        hungRefresh = CompletableDeferred()

        var rescued: Boolean? = null
        launch { rescued = queue.replayCurrent(positionMs = 3_013) }
        advanceTimeBy(RESCUE_MS)
        assertEquals("the rescue should be waiting on the bad link", listOf("B"), refreshCalls)

        queue.playNow(episode("A"))
        advanceTimeBy(RESCUE_MS)
        hungRefresh?.complete(Unit)
        advanceUntilIdle()

        assertEquals(
            "B was routed again after A started: ${controller.played}",
            listOf("B", "A"),
            controller.played,
        )
        assertEquals(MediaItemId("A"), controller.state.value?.itemId)
        assertEquals("a dropped rescue answers true, so nothing treats B as unplayable", true, rescued)
    }

    @Test
    fun `a rescue that finishes its refresh after A started cannot slip past even if it was not cancelled`() =
        runTest(dispatcher) {
            val queue = queue()
            queue.playAll(listOf(episode("B")))
            advanceUntilIdle()
            hungRefresh = CompletableDeferred()
            refreshIgnoresCancel = true

            launch { queue.replayCurrent(positionMs = 3_013) }
            advanceTimeBy(RESCUE_MS)
            queue.playNow(episode("A"))
            runCurrent()
            hungRefresh?.complete(Unit)
            advanceUntilIdle()

            assertFalse("B replayed over A", controller.played.drop(1).contains("B"))
            assertEquals(MediaItemId("A"), controller.state.value?.itemId)
        }

    @Test
    fun `a rescue asked about an item that is no longer current is dropped at once`() = runTest(dispatcher) {
        val queue = queue()
        queue.playAll(listOf(episode("B")))
        advanceUntilIdle()
        queue.playNow(episode("A"))
        advanceUntilIdle()

        val rescued = queue.replayCurrent(positionMs = 3_013, expected = MediaItemId("B"), askedBy = "stall")
        advanceUntilIdle()

        assertTrue(rescued)
        assertEquals(listOf("B", "A"), controller.played)
        assertEquals("a dropped rescue must not even ask the source to refresh", emptyList<String>(), refreshCalls)
    }

    @Test
    fun `a rescue for the item that is still playing carries on and replays it`() = runTest(dispatcher) {
        val queue = queue()
        queue.playAll(listOf(episode("B")))
        advanceUntilIdle()

        val rescued = queue.replayCurrent(positionMs = 3_013, expected = MediaItemId("B"), askedBy = "stall")
        advanceUntilIdle()

        assertTrue(rescued)
        assertEquals(listOf("B", "B"), controller.played)
        assertEquals(3_013L, controller.lastStartPositionMs)
    }

    private companion object {
        const val RESCUE_MS = 26_000L
    }
}
