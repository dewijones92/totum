package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.DecodeLimits
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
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
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AGaplessPickSaysWhichPictureItChoseTest {

    private val lines = mutableListOf<String>()
    private lateinit var previousSink: Diag.Sink
    private var speed = 2f
    private var cap = Int.MAX_VALUE
    private val limits = DecodeLimits()

    @Before
    fun listen() {
        previousSink = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
    }

    @After
    fun stopListening() {
        Diag.sink = previousSink
    }

    private fun launcher() = VideoPlaybackLauncher(
        resolver = VideoResolver(LadderEngine(), SkipSegmentSource { emptyList() }),
        playback = FakePlaybackController(),
        watchHistory = FakeYouTubeWatchHistory(),
        playHistory = InMemoryPlayHistoryStore(),
        preferredMaxHeight = { cap },
        playbackSpeed = { speed },
        decodeLimits = limits,
        clockMs = { NOW_MS },
    )

    @Test
    fun `arming the next video logs the picture it chose and every reason that shaped the choice`() = runTest {
        limits.noteStarved("av01.0.04M.08", PictureRung(480, 30), 2f, NOW_MS)
        cap = 720

        launcher().arm(listing(), watch(), audioOnly = false)

        val line = lines.single { "armed" in it && ID in it }
        assertTrue(line, " as 360p" in line)
        assertTrue(line, "networkCap=720p" in line)
        assertTrue(line, "speed=2.0x" in line)
        assertTrue(line, "deviceLimits=av01 480p30@2x (applies at 2.0x)" in line)
        assertTrue(line, "offered=" in line)
    }

    @Test
    fun `arming a video as sound only says why there is no picture`() = runTest {
        launcher().arm(listing(), watch(), audioOnly = true)

        val line = lines.single { "armed" in it && ID in it }
        assertTrue(line, "sound only" in line)
        assertTrue(line, "picture refused earlier" in line)
    }

    private class LadderEngine : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl): ExtractionResult = ExtractionResult.Success(
            MediaMetadata(
                id = ID,
                title = "Video",
                uploader = null,
                durationSeconds = 600,
                thumbnailUrl = null,
                formats = listOf(
                    video(720, "av01.0.08M.08"),
                    video(480, "av01.0.04M.08"),
                    video(360, "avc1.4d401e"),
                    MediaFormat(
                        formatId = "140",
                        container = "m4a",
                        width = null,
                        height = null,
                        hasVideo = false,
                        hasAudio = true,
                        fileSizeBytes = null,
                        url = "https://cdn.example/$ID/audio",
                        videoCodec = null,
                        audioCodec = "mp4a.40.2",
                    ),
                ),
            ),
        )

        private fun video(height: Int, codec: String) = MediaFormat(
            formatId = "v$height",
            container = "mp4",
            width = height * 16 / 9,
            height = height,
            hasVideo = true,
            hasAudio = false,
            fileSizeBytes = null,
            url = "https://cdn.example/$ID/${height}p30",
            videoCodec = codec,
            audioCodec = null,
            fps = 30,
        )
    }

    private fun listing() = MediaItem(
        id = MediaItemId(ID),
        sourceId = SourceId("youtube"),
        title = "Video",
        publishedAt = null,
        duration = null,
        mediaUrl = watch(),
    )

    private fun watch() = HttpUrl.of("https://www.youtube.com/watch?v=$ID")

    private companion object {
        const val ID = "abc"
        const val NOW_MS = 1_000_000L
    }
}
