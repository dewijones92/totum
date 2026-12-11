package com.dewijones92.totum.moments

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.moments.Moment
import com.dewijones92.totum.data.queue.fake.InMemoryQueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.queue.PlaybackQueue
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

class MomentActionsTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val progress = InMemoryPlaybackProgressStore()
    private val queue = PlaybackQueue(
        controller,
        VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
        ),
        CoroutineScope(dispatcher),
        InMemoryQueueStore(),
        clock = { 1_000L },
    )
    private val actions = MomentActions(controller, queue, progress)

    private fun episode(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("feed"),
        title = "Title $id",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://feeds.example.com/$id.mp3"),
    )

    private fun moment(id: String, atMs: Long) = Moment("m1", id, "Title $id", atMs, "Moment", 1_000L)

    private fun playing(id: String) = PlaybackState(
        itemId = MediaItemId(id),
        title = id,
        artist = null,
        artworkUrl = null,
        isPlaying = true,
        positionMs = 10_000,
        durationMs = 3_600_000,
        speed = 1f,
        wantsToPlay = true,
    )

    @Test
    fun `a moment of the item playing seeks there and starts nothing`() = runTest(dispatcher) {
        controller.emitState(playing("ep"))

        val done = actions.play(episode("ep"), moment("ep", 754_000), "the player")
        advanceUntilIdle()

        assertTrue(done)
        assertEquals(754_000L, controller.state.value!!.positionMs)
        assertEquals(emptyList<String>(), controller.played)
    }

    @Test
    fun `a moment of an item that is not playing plays it from there`() = runTest(dispatcher) {
        controller.emitState(playing("other"))

        val done = actions.play(episode("ep"), moment("ep", 754_000), "the item page")
        advanceUntilIdle()

        assertTrue(done)
        assertEquals(754_000L, progress.resumePositionMs(MediaItemId("ep")))
        assertEquals(listOf("ep"), queue.state.value.entries.map { it.item.item.id.value })
    }

    @Test
    fun `an item with nothing to play is refused and left alone`() = runTest(dispatcher) {
        val unplayable = episode("ep").copy(mediaUrl = null)

        val done = actions.play(unplayable, moment("ep", 1_000), "the item page")
        advanceUntilIdle()

        assertFalse(done)
        assertEquals(null, progress.resumePositionMs(MediaItemId("ep")))
    }
}
