package com.dewijones92.totum.queue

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
import com.dewijones92.totum.video.CaptionsBeside
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * A stream that was still fetching its subtitles must not start over something played after it.
 *
 * A torrent's sidecar subtitles take 1.5 s to fetch, or 8 s after an earlier timeout. `route` checked that nothing
 * newer had started only before the route began, so tapping a film and then, a few seconds later, a downloaded
 * podcast started the podcast and then replaced it with the film.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ASlowSubtitleFetchDoesNotStartTheStreamOverANewerPlayTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()

    private fun queue() = PlaybackQueue(
        controller = controller,
        launcher = VideoPlaybackLauncher(
            VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
            controller,
            FakeYouTubeWatchHistory(),
            InMemoryPlayHistoryStore(),
            captionsBeside = CaptionsBeside(
                inAFile = {
                    delay(SUBTITLE_MS)
                    emptyList()
                },
            ),
        ),
        scope = CoroutineScope(dispatcher),
        localCopy = { id -> if (id.value == "pod") LocalCopy(POD_PATH, audioOnly = true) else null },
    )

    private fun streamed(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("torrent"),
            title = "Film $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://home.test/ts/stream/$id.mkv"),
        ),
        handle = PlayHandle.Podcast(audioUrl = HttpUrl.of("https://home.test/ts/audio/$id/index.m3u8")),
    )

    private fun downloaded(id: String) = PlayableItem(
        item = MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = "Podcast $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        handle = PlayHandle.Podcast(audioUrl = HttpUrl.of("https://feed.test/$id.mp3")),
    )

    @Test
    fun `a film still fetching subtitles does not replace the podcast tapped after it`() = runTest(dispatcher) {
        val queue = queue()

        launch { queue.playNow(streamed("film")) }
        advanceTimeBy(TAP_GAP_MS)
        launch { queue.playNow(downloaded("pod")) }
        advanceUntilIdle()

        assertEquals("the film was started over the podcast: ${controller.played}", listOf("pod"), controller.played)
        assertEquals(POD_PATH, controller.lastLocalPath)
    }

    @Test
    fun `with nothing newer the film still plays once its subtitles arrive`() = runTest(dispatcher) {
        val queue = queue()

        launch { queue.playNow(streamed("film")) }
        advanceUntilIdle()

        assertEquals(listOf("film"), controller.played)
    }

    private companion object {
        const val SUBTITLE_MS = 8_000L
        const val TAP_GAP_MS = 2_000L
        const val POD_PATH = "/data/user/0/com.dewijones92.totum/files/downloads/pod.media"
    }
}
