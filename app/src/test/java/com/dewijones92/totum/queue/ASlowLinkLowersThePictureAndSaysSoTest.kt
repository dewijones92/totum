package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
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
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.YtDlpEngine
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ASlowLinkLowersThePictureAndSaysSoTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val launcher = VideoPlaybackLauncher(
        VideoResolver(TwoHeights(), SkipSegmentSource { emptyList() }),
        controller,
        FakeYouTubeWatchHistory(),
        InMemoryPlayHistoryStore(),
    )
    private val queue = PlaybackQueue(controller, launcher, CoroutineScope(dispatcher), InMemoryQueueStore())

    private fun playedHeight(): String? = controller.lastItem?.mediaUrl?.value?.substringAfterLast("/")

    private fun TestScope.notices(): List<QueueNotice> {
        val heard = mutableListOf<QueueNotice>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { queue.notices.collect { heard += it } }
        return heard
    }

    @Test
    fun `a height picked by hand goes down in its place and the screen says so`() = runTest(dispatcher) {
        val heard = notices()
        queue.playNow(video("aaa"))
        advanceUntilIdle()
        launcher.selectQuality("1080")

        assertTrue(queue.playCurrentOneHeightLower(AT_MS, expected = MediaItemId("aaa")))
        advanceUntilIdle()

        assertEquals("360p", playedHeight())
        assertEquals(AT_MS, controller.lastStartPositionMs)
        assertEquals(listOf(QueueNotice.PictureLoweredForTheLink("360p")), heard.lowered())
    }

    @Test
    fun `a picture lowered on a TV does not blame this phone's connection`() = runTest(dispatcher) {
        val heard = notices()
        queue.playNow(video("aaa"))
        advanceUntilIdle()
        controller.emitState(controller.state.value?.copy(onCastDevice = true))

        assertTrue(queue.playCurrentOneHeightLower(AT_MS))
        advanceUntilIdle()

        assertEquals("360p", playedHeight())
        assertEquals(emptyList<QueueNotice>(), heard.lowered())
    }

    @Test
    fun `at the lowest height nothing changes and nothing is said`() = runTest(dispatcher) {
        val heard = notices()
        queue.playNow(video("aaa"))
        advanceUntilIdle()
        launcher.selectQuality("360")

        assertFalse(queue.playCurrentOneHeightLower(AT_MS, expected = MediaItemId("aaa")))
        advanceUntilIdle()

        assertEquals("360p", playedHeight())
        assertEquals(emptyList<QueueNotice>(), heard.lowered())
    }

    @Test
    fun `a stall of a video already left does not lower the one that plays now`() = runTest(dispatcher) {
        val heard = notices()
        queue.playNow(video("bbb"))
        advanceUntilIdle()

        assertTrue(queue.playCurrentOneHeightLower(AT_MS, expected = MediaItemId("aaa")))
        advanceUntilIdle()

        assertEquals("1080p", playedHeight())
        assertEquals(emptyList<QueueNotice>(), heard.lowered())
    }

    private fun List<QueueNotice>.lowered() = filterIsInstance<QueueNotice.PictureLoweredForTheLink>()

    private fun video(id: String): PlayableItem {
        val watch = HttpUrl.of("https://www.youtube.com/watch?v=$id")
        return PlayableItem(
            item = MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("youtube"),
                title = "Video $id",
                publishedAt = null,
                duration = null,
                mediaUrl = watch,
            ),
            handle = PlayHandle.Video(watch),
        )
    }

    private class TwoHeights : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl): ExtractionResult {
            val id = url.value.substringAfterLast('=')
            return ExtractionResult.Success(
                MediaMetadata(
                    id = id,
                    title = "Video $id",
                    uploader = null,
                    durationSeconds = 600,
                    thumbnailUrl = null,
                    formats = listOf(format(id, 1080), format(id, 360), format(id, null)),
                ),
            )
        }

        private fun format(id: String, height: Int?) = MediaFormat(
            formatId = height?.let { "v$it" } ?: "a",
            container = if (height == null) "m4a" else "mp4",
            width = height?.let { it * 16 / 9 },
            height = height,
            hasVideo = height != null,
            hasAudio = height == null,
            fileSizeBytes = null,
            url = "https://cdn.test/$id/${height?.let { "${it}p" } ?: "audio"}",
            videoCodec = "avc1.640028".takeIf { height != null },
            audioCodec = "mp4a.40.2".takeIf { height == null },
        )
    }

    private companion object {
        const val AT_MS = 61_000L
    }
}
