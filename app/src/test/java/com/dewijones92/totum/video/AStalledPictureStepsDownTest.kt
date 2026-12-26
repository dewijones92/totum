package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.DecodeLimits
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AStalledPictureStepsDownTest {

    private val playback = FakePlaybackController()
    private val choices = StreamChoices(deviceLanguages = { listOf("en") })

    private var speed = 1f
    private val learned = mutableListOf<String>()
    private val decodeLimits = DecodeLimits()

    private fun launcher(maxHeight: Int = Int.MAX_VALUE) = VideoPlaybackLauncher(
        resolver = VideoResolver(
            LadderEngine(),
            SkipSegmentSource { emptyList() },
            preferredAudioLanguages = choices::preferredAudioLanguages,
        ),
        playback = playback,
        watchHistory = FakeYouTubeWatchHistory(),
        playHistory = InMemoryPlayHistoryStore(),
        preferredMaxHeight = { maxHeight },
        choices = choices,
        playbackSpeed = { speed },
        decodeLimits = decodeLimits,
        onDecodeLimitsLearned = { learned += it.export() },
        clockMs = { NOW_MS },
    )

    private fun playedRung(): String? = playback.lastItem?.mediaUrl?.value?.substringAfterLast("/")

    @Test
    fun `the first step keeps the height and lowers the frame rate`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        assertEquals("1080p60", playedRung())

        val now = launcher.stepPictureDown(FIRST, IDLE_MS, WHY)

        assertEquals(PictureRung(1080, 30), now)
        assertEquals("1080p30", playedRung())
    }

    @Test
    fun `the second step lowers the height`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        launcher.stepPictureDown(FIRST, IDLE_MS, WHY)

        val now = launcher.stepPictureDown(FIRST, IDLE_MS, WHY)

        assertEquals(PictureRung(720, 30), now)
        assertEquals("720p30", playedRung())
    }

    @Test
    fun `it never goes below the lowest rung and says so by not stepping`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        repeat(STEPS_TO_THE_BOTTOM) { launcher.stepPictureDown(FIRST, IDLE_MS, WHY) }
        assertEquals("360p30", playedRung())

        val now = launcher.stepPictureDown(FIRST, IDLE_MS, WHY)

        assertNull(now)
        assertEquals("360p30", playedRung())
    }

    @Test
    fun `the drop is remembered for that video only`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        launcher.stepPictureDown(FIRST, IDLE_MS, WHY)

        launcher.play(listing(SECOND), watch(SECOND))

        assertEquals("the next video opens at its best", "1080p60", playedRung())
        launcher.play(listing(FIRST), watch(FIRST))
        assertEquals("and this one stays lowered", "1080p30", playedRung())
    }

    @Test
    fun `the height you chose by hand is left exactly as it was`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        launcher.selectQuality("720")
        assertEquals(720, choices.height)

        launcher.stepPictureDown(FIRST, IDLE_MS, WHY)

        assertEquals("720p30", playedRung())
        assertEquals(720, choices.height)
    }

    @Test
    fun `a stall nobody chose a height for leaves the remembered height unset`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))

        launcher.stepPictureDown(FIRST, IDLE_MS, WHY)

        assertNull(choices.height)
    }

    @Test
    fun `the network cap still applies on top of the ceiling`() = runTest {
        val launcher = launcher(maxHeight = 720)
        launcher.play(listing(FIRST), watch(FIRST))
        assertEquals("720p60", playedRung())

        launcher.stepPictureDown(FIRST, IDLE_MS, WHY)

        assertEquals("720p30", playedRung())
        assertEquals(PictureCeiling(720, 30), launcher.pictureCeilingOf(FIRST))
    }

    @Test
    fun `a stall report for a video that is not the one playing is ignored`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))

        val now = launcher.stepPictureDown(SECOND, IDLE_MS, WHY)

        assertNull(now)
        assertEquals("1080p60", playedRung())
        assertNull(launcher.pictureCeilingOf(SECOND))
    }

    @Test
    fun `picking a quality by hand lifts the automatic ceiling`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        launcher.stepPictureDown(FIRST, IDLE_MS, WHY)

        launcher.selectQuality("1080")

        assertNull(launcher.pictureCeilingOf(FIRST))
        assertEquals("1080p60", playedRung())
    }

    @Test
    fun `a decoder that starved at double speed makes the next video at double speed open lower`() = runTest {
        speed = 2f
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        assertEquals("1080p60", playedRung())

        launcher.stepPictureDown(FIRST, IDLE_MS, WHY, decoderSpeed = 2f)
        launcher.play(listing(SECOND), watch(SECOND))

        assertEquals("the device is not trusted with 1080p60 at 2x again", "1080p30", playedRung())
        assertEquals("and the lesson was handed on to be stored", 1, learned.size)
    }

    @Test
    fun `what the device has learned is spelled out for the diagnostics report`() = runTest {
        speed = 2f
        val launcher = launcher()
        assertEquals("not learned yet reads as none", "none", launcher.decodeLimitsExplained())
        launcher.play(listing(FIRST), watch(FIRST))

        launcher.stepPictureDown(FIRST, IDLE_MS, WHY, decoderSpeed = 2f)

        val report = launcher.decodeLimitsExplained()
        assertEquals("the same string the starved line prints", decodeLimits.explain(2f, NOW_MS), report)
        assertTrue("the learned limit and where it applies: $report", "1080p" in report && "2.0x" in report)
    }

    @Test
    fun `the same device is still trusted with the full picture at normal speed`() = runTest {
        speed = 2f
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        launcher.stepPictureDown(FIRST, IDLE_MS, WHY, decoderSpeed = 2f)

        speed = 1f
        launcher.play(listing(SECOND), watch(SECOND))

        assertEquals("1080p60", playedRung())
    }

    @Test
    fun `a step for a weak network teaches the device nothing`() = runTest {
        speed = 2f
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))

        launcher.stepPictureDown(FIRST, IDLE_MS, WHY)
        launcher.play(listing(SECOND), watch(SECOND))

        assertEquals("1080p60", playedRung())
        assertEquals(emptyList<String>(), learned)
    }

    @Test
    fun `a rung the device refused is not offered back by a hand pick`() = runTest {
        speed = 2f
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        launcher.stepPictureDown(FIRST, IDLE_MS, WHY, decoderSpeed = 2f)

        launcher.selectQuality("1080")

        assertEquals("a hand pick is the viewer's call", "1080p60", playedRung())
    }

    @Test
    fun `asking for the subtitles again plays the same picture on from where it is`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        launcher.selectQuality("720")
        playback.seekTo(PLACE_MS)

        assertTrue(launcher.askForSubtitlesAgain(MediaItemId(FIRST)))

        assertEquals("720p60", playedRung())
        assertEquals(PLACE_MS, playback.lastStartPositionMs)
    }

    @Test
    fun `asking for the subtitles of another video does not bring this one back`() = runTest {
        val launcher = launcher()
        launcher.play(listing(FIRST), watch(FIRST))
        val playedBefore = playback.played.size

        assertFalse(launcher.askForSubtitlesAgain(MediaItemId(SECOND)))

        assertEquals(playedBefore, playback.played.size)
    }

    private class LadderEngine : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl): ExtractionResult {
            val id = url.value.substringAfterLast('=')
            return ExtractionResult.Success(
                MediaMetadata(
                    id = id,
                    title = "Video $id",
                    uploader = null,
                    durationSeconds = 600,
                    thumbnailUrl = null,
                    formats = listOf(
                        video(id, 1080, 60),
                        video(id, 1080, 30),
                        video(id, 720, 60),
                        video(id, 720, 30),
                        video(id, 360, 30),
                        audio(id),
                    ),
                ),
            )
        }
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
        const val FIRST = "aaa"
        const val SECOND = "bbb"
        const val IDLE_MS = 10_000L
        const val PLACE_MS = 61_000L
        const val NOW_MS = 1_000_000L
        const val WHY = "test"
        const val STEPS_TO_THE_BOTTOM = 3

        fun watch(id: String) = HttpUrl.of("https://www.youtube.com/watch?v=$id")

        fun video(id: String, height: Int, fps: Int) = MediaFormat(
            formatId = "v$height-$fps",
            container = "mp4",
            width = height * 16 / 9,
            height = height,
            hasVideo = true,
            hasAudio = false,
            fileSizeBytes = null,
            url = "https://cdn.test/$id/${height}p$fps",
            videoCodec = "avc1.640028",
            audioCodec = null,
            fps = fps,
        )

        fun audio(id: String) = MediaFormat(
            formatId = "a",
            container = "m4a",
            width = null,
            height = null,
            hasVideo = false,
            hasAudio = true,
            fileSizeBytes = null,
            url = "https://cdn.test/$id/audio",
            videoCodec = null,
            audioCodec = "mp4a.40.2",
        )
    }
}
