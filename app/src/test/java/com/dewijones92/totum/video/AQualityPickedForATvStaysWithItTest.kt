package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.VideoRung
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A TV picks the best it can show from what it is offered, so a pick counts there only when the offer ends at it. */
@OptIn(ExperimentalCoroutinesApi::class)
class AQualityPickedForATvStaysWithItTest {

    private val playback = FakePlaybackController()
    private val launcher = VideoPlaybackLauncher(
        VideoResolver(LadderEngine(), SkipSegmentSource { emptyList() }),
        playback,
        FakeYouTubeWatchHistory(),
        InMemoryPlayHistoryStore(),
    )

    private suspend fun play(id: String) = launcher.play(listing(id), watch(id))

    private fun pick(height: Int) =
        launcher.selectQuality(launcher.quality.value.options.first { it.height == height }.id)

    private fun List<VideoRung>.heights() = map { it.height }.distinct().sorted()

    private fun offered() = playback.lastVideoLadder.heights()

    private fun onThePhone() = playback.lastItem?.mediaUrl?.value?.substringAfterLast("/h")?.toInt()

    @Test
    fun `the TV starts with the best, and a pick is the most that it gets, with the next video too`() = runTest {
        playback.castDeviceFlow.value = "Plain TV"
        play("a")
        assertEquals(listOf(360, 720, 1080), offered())
        assertNull(launcher.quality.value.atMostThere)

        pick(720)
        assertEquals(listOf(360, 720), offered())
        assertEquals(720, launcher.quality.value.atMostThere)

        play("b")
        assertEquals("the next video", listOf(360, 720), offered())
        launcher.arm(listing("a"), watch("a"), audioOnly = false)
        assertEquals("the next one without a gap", listOf(360, 720), playback.armedVideoLadder.heights())

        launcher.play(listing("a"), watch("a"))
        launcher.sendAtMost(null)
        assertEquals("the best takes the limit away", listOf(360, 720, 1080), offered())
        assertNull(launcher.quality.value.atMostThere)
    }

    @Test
    fun `the pick ends when the TV is let go`() = runTest {
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { launcher.followTheDevice() }
        playback.castDeviceFlow.value = "Plain TV"
        play("a")
        pick(360)
        play("b")
        assertEquals(listOf(360), offered())

        playback.castDeviceFlow.value = null
        playback.castDeviceFlow.value = "Plain TV"
        play("b")
        assertEquals("the same TV, another time", listOf(360, 720, 1080), offered())
    }

    @Test
    fun `a pick for one TV is no limit on another one, nor on this phone`() = runTest {
        playback.castDeviceFlow.value = "Plain TV"
        play("a")
        pick(360)

        playback.castDeviceFlow.value = "Other TV"
        play("b")
        assertEquals(listOf(360, 720, 1080), offered())
        assertNull(launcher.quality.value.atMostThere)

        playback.castDeviceFlow.value = null
        play("a")
        assertEquals(1080, onThePhone())
    }

    @Test
    fun `a pick on this phone is no limit on a TV`() = runTest {
        play("a")
        pick(360)
        assertEquals(360, onThePhone())

        playback.castDeviceFlow.value = "Plain TV"
        play("a")
        assertEquals(listOf(360, 720, 1080), offered())
    }

    @Test
    fun `where everything is higher than the pick, the lowest there is goes to the TV`() = runTest {
        playback.castDeviceFlow.value = "Plain TV"
        play("a")
        pick(360)

        play(ONLY_HIGH)
        assertEquals(listOf(720), offered())
    }

    private class LadderEngine : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl): ExtractionResult {
            val id = url.value.substringAfterLast('=')
            val heights = if (id == ONLY_HIGH) listOf(720, 1080) else listOf(360, 720, 1080)
            return ExtractionResult.Success(
                MediaMetadata(
                    id = id,
                    title = "Video $id",
                    uploader = null,
                    durationSeconds = 600,
                    thumbnailUrl = null,
                    formats = heights.map { picture(id, it) } + SOUND,
                ),
            )
        }

        private fun picture(id: String, height: Int) = MediaFormat(
            "$height", "mp4", height * 16 / 9, height, true, false, 1_000L * height,
            "https://x.test/$id/h$height", "avc1.640028", null,
        )
    }

    private fun listing(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("youtube"),
        title = "Video $id",
        publishedAt = null,
        duration = null,
        mediaUrl = watch(id),
    )

    private companion object {
        const val ONLY_HIGH = "high"
        val SOUND = MediaFormat(
            "140", "m4a", null, null, false, true, 500_000,
            "https://x.test/audio", null, "mp4a.40.2",
        )

        fun watch(id: String) = HttpUrl.of("https://www.youtube.com/watch?v=$id")
    }
}
