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
import com.dewijones92.totum.innertube.player.PlayableFormat
import com.dewijones92.totum.innertube.player.PlayerDetails
import com.dewijones92.totum.innertube.player.PlayerResult
import com.dewijones92.totum.innertube.player.StreamingData
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ALiveItemStartsAtTheRememberedPictureTest {

    private val lines = mutableListOf<String>()
    private lateinit var previousSink: Diag.Sink
    private var cap = Int.MAX_VALUE
    private val limits = DecodeLimits()
    private val choices = StreamChoices()
    private val playback = FakePlaybackController()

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
        resolver = VideoResolver(
            engine = NeverAsked(),
            skipSegments = SkipSegmentSource { emptyList() },
            playerStreams = object : PlayerStreams {
                override suspend fun playerFor(videoId: String) = liveAnswer()
                override suspend fun signedInFor(videoId: String, describe: Boolean) = liveAnswer()
            },
        ),
        playback = playback,
        watchHistory = FakeYouTubeWatchHistory(),
        playHistory = InMemoryPlayHistoryStore(),
        preferredMaxHeight = { cap },
        choices = choices,
        decodeLimits = limits,
        clockMs = { NOW_MS },
    )

    @Test
    fun `on a good link a live item starts at the picture you chose, not at the lowest rendition`() = runTest {
        choices.chooseHeight(1080)
        val launcher = launcher()

        launcher.play(listing(), watch())

        assertEquals(PictureRung(1080, 60), playback.lastPinnedPicture)
        val line = lines.single { "stream" in it && ID in it && "live manifest" in it }
        assertTrue(line, "offered=1080p60/720p60/480p30/360p30/240p30" in line)
        assertTrue(line, "chose=1080p60 because remembered=1080p" in line)
    }

    @Test
    fun `with nothing chosen and no limit a live item starts at the tallest rendition and says so`() = runTest {
        launcher().play(listing(), watch())

        assertEquals(PictureRung(1080, 60), playback.lastPinnedPicture)
        val line = lines.single { "stream" in it && ID in it && "live manifest" in it }
        assertTrue(line, "chose=1080p60 because nothing limits it, so the tallest offered" in line)
    }

    @Test
    fun `the quality chooser lists the live renditions`() = runTest {
        val launcher = launcher()

        launcher.play(listing(), watch())

        val state = launcher.quality.value
        assertEquals(listOf("1080p60", "720p60", "480p30", "360p30", "240p30"), state.options.map { it.rung.text })
        assertEquals("1080", state.selectedId)
    }

    @Test
    fun `the network cap still caps a live start`() = runTest {
        choices.chooseHeight(1080)
        cap = 720

        launcher().play(listing(), watch())

        assertEquals(PictureRung(720, 60), playback.lastPinnedPicture)
        val line = lines.single { "stream" in it && ID in it && "live manifest" in it }
        assertTrue(line, "chose=720p60 because remembered=1080p networkCap=720p" in line)
    }

    @Test
    fun `what this device learned it cannot decode still caps a live start`() = runTest {
        limits.noteStarved("vp09.00.40.08", PictureRung(1080, 60), 1f, NOW_MS)

        launcher().play(listing(), watch())

        assertEquals(PictureRung(720, 60), playback.lastPinnedPicture)
    }

    @Test
    fun `choosing a live rendition by hand pins that one and remembers its height`() = runTest {
        val launcher = launcher()
        launcher.play(listing(), watch())

        launcher.selectQuality("480")

        assertEquals(PictureRung(480, 30), playback.lastPinnedPicture)
        assertEquals(480, choices.height)
        assertEquals("480", launcher.quality.value.selectedId)
    }

    @Test
    fun `a stalled live picture steps down to the next rendition through the same pin`() = runTest {
        val launcher = launcher()
        launcher.play(listing(), watch())

        val next = launcher.stepPictureDown(ID, 10_000, "no frames drawn")

        assertEquals(PictureRung(720, 60), next)
        assertEquals(PictureRung(720, 60), playback.lastPinnedPicture)
    }

    private fun liveAnswer() = PlayerResult.Success(
        streaming = StreamingData(
            formats = listOf(
                video(303, 1080, 60),
                video(302, 720, 60),
                video(244, 480, 30),
                video(243, 360, 30),
                video(242, 240, 30),
                PlayableFormat(
                    itag = 140,
                    mimeType = "audio/mp4; codecs=\"mp4a.40.2\"",
                    height = null,
                    bitrate = 128_000,
                    url = HttpUrl.of("https://cdn.example/$ID/live?live=1&itag=140"),
                ),
            ),
            liveManifestUrl = HttpUrl.of("http://127.0.0.1:8766/live/$ID.mpd"),
        ),
        details = PlayerDetails(
            videoId = ID,
            title = "Live",
            author = null,
            channelId = null,
            lengthSeconds = null,
            thumbnailUrl = null,
            description = null,
            isLive = true,
        ),
    )

    private fun video(itag: Int, height: Int, fps: Int) = PlayableFormat(
        itag = itag,
        mimeType = "video/webm; codecs=\"vp09.00.40.08\"",
        height = height,
        width = height * 16 / 9,
        bitrate = height * 4_000L,
        url = HttpUrl.of("https://cdn.example/$ID/live?live=1&itag=$itag"),
        fps = fps,
    )

    private class NeverAsked : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl): ExtractionResult =
            ExtractionResult.Failure.Extractor("the account answers live items first")
    }

    private fun listing() = MediaItem(
        id = MediaItemId(ID),
        sourceId = SourceId("youtube"),
        title = "Live",
        publishedAt = null,
        duration = null,
        mediaUrl = watch(),
    )

    private fun watch() = HttpUrl.of("https://www.youtube.com/watch?v=$ID")

    private companion object {
        const val ID = "j0HGMlQw75Y"
        const val NOW_MS = 1_000_000L
    }
}
