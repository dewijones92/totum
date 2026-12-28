package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.EngineDownloadStrategy
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.DownloadRequest
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ABestDownloadIsTheBestThisDeviceDecodesTest {

    @get:Rule
    val folder: TemporaryFolder = TemporaryFolder()

    private class RecordingEngine : YtDlpEngine by FakeYtDlpEngine() {
        val selectors: MutableList<String?> = mutableListOf()

        override fun download(request: DownloadRequest): Flow<DownloadEvent> = flow {
            selectors += request.formatId
            emit(DownloadEvent.Started(request.url))
        }
    }

    private val fireTablet = PhoneCodecs(
        listOf(
            PhoneDecoder("avc", 1080, hardware = true),
            PhoneDecoder("hevc", 1080, hardware = true),
            PhoneDecoder("vp9", 1080, hardware = true),
            PhoneDecoder("vp8", 1080, hardware = true),
            PhoneDecoder("av1", 2160, hardware = false),
        ),
    )

    private val pixel = PhoneCodecs(
        listOf("avc", "hevc", "vp9", "vp8", "av1").map { PhoneDecoder(it, 4320, hardware = true) },
    )

    private val url = HttpUrl.of("https://www.youtube.com/watch?v=vid")
    private val item = PlayableItem(
        MediaItem(
            MediaItemId("vid"),
            SourceId("youtube"),
            "a video",
            publishedAt = null,
            duration = null,
            mediaUrl = url,
        ),
        PlayHandle.Video(url),
    )

    private suspend fun selectorFor(support: VideoCodecSupport, maxHeight: Int? = null): String? {
        val engine = RecordingEngine()
        EngineDownloadStrategy(
            engine,
            videoCodecsToAvoid = support::codecsToAvoid,
            bestHeight = support::bestHeight,
        ).download(item, folder.newFile("out-${System.nanoTime()}.mp4"), false, maxHeight).toList()
        return engine.selectors.single()
    }

    private val noAv1 = "[vcodec!^=?av01][vcodec!^=?av1]"

    @Test
    fun `best on a tablet that decodes VP9 only to 1080p is capped at 1080p, not 4K VP9 it cannot play`() = runTest {
        assertEquals(
            "bv*[height<=1080]$noAv1+ba/b[height<=1080]/bv*$noAv1+ba/b",
            selectorFor(fireTablet),
        )
    }

    @Test
    fun `best on a device that decodes everything stays uncapped`() = runTest {
        assertEquals("bv*+ba/b", selectorFor(pixel))
    }

    @Test
    fun `an explicit height still wins over the device's best`() = runTest {
        assertEquals(
            "bv*[height<=720]$noAv1+ba/b[height<=720]/bv*$noAv1+ba/b",
            selectorFor(fireTablet, maxHeight = 720),
        )
    }

    @Test
    fun `the best height and each codec's reach are read from the same decoder answers streaming uses`() {
        assertEquals(1080, fireTablet.bestHeight())
        assertNull(pixel.bestHeight())
        assertEquals(1080, fireTablet.reach(VideoCodecFamily.VP9))
        assertEquals(2160, fireTablet.reach(VideoCodecFamily.AV1))
        assertNull(PhoneCodecs(emptyList()).bestHeight())
    }

    @Test
    fun `a tablet with software 4K VP9 and hardware 1080p VP9 caps local downloads at 1080p`() = runTest {
        val hw1080WithSw4k = object : VideoCodecSupport {
            override fun canDecode(codec: String?, width: Int?, height: Int?): Boolean = (height ?: 0) <= 2160

            override fun isHardware(codec: String?, width: Int?, height: Int?): Boolean =
                VideoCodecFamily.of(codec) != VideoCodecFamily.AV1 && (height ?: 0) <= 1080
        }

        assertEquals(1080, hw1080WithSw4k.reach(VideoCodecFamily.VP9))
        assertEquals(1080, hw1080WithSw4k.bestHeight())
        assertTrue("it can show 4K, though not well", hw1080WithSw4k.decodesAtAll(2160))
        assertFalse(hw1080WithSw4k.decodesAtAll(4320))
        assertEquals(
            "bv*[height<=1080]$noAv1+ba/b[height<=1080]/bv*$noAv1+ba/b",
            selectorFor(hw1080WithSw4k),
        )
    }

    @Test
    fun `an explicit height above the device reach is capped to hardware reach`() = runTest {
        assertEquals(
            "bv*[height<=1080]$noAv1+ba/b[height<=1080]/bv*$noAv1+ba/b",
            selectorFor(fireTablet, maxHeight = 2160),
        )
    }

    @Test
    fun `hardware 4K HEVC and AVC do not uncap a download, since YouTube publishes neither that tall`() = runTest {
        val tallOnlyInOthers = PhoneCodecs(
            listOf(
                PhoneDecoder("avc", 2160, hardware = true),
                PhoneDecoder("hevc", 2160, hardware = true),
                PhoneDecoder("vp9", 1080, hardware = true),
                PhoneDecoder("vp8", 1080, hardware = true),
                PhoneDecoder("av1", 2160, hardware = false),
            ),
        )

        assertEquals(1080, tallOnlyInOthers.bestHeight())
        assertFalse(
            "HEVC and AVC decoders do not help with a YouTube copy",
            PhoneCodecs(listOf(PhoneDecoder("avc", 2160, true), PhoneDecoder("hevc", 2160, true))).decodesAtAll(2160),
        )
        assertEquals(
            "bv*[height<=1080]$noAv1+ba/b[height<=1080]/bv*$noAv1+ba/b",
            selectorFor(tallOnlyInOthers),
        )
    }

    @Test
    fun `a copy meant for the Pi has no height cap, and still avoids what the asking tablet cannot decode`() = runTest {
        val engine = RecordingEngine()
        val resolver = VideoResolver(engine, SkipSegmentSource { emptyList() }, codecSupport = fireTablet)
        val piDownloads = videoAndPodcastDownloads(
            engine = engine,
            preferredAudioLanguages = { emptyList() },
            resolver = resolver,
            transferClient = OkHttpClient(),
            sabr = SabrRoute.NONE,
            codecs = fireTablet,
            capToDeviceReach = false,
        )

        piDownloads.download(item, folder.newFile("pi-${System.nanoTime()}.mp4"), audioOnly = false, maxHeight = null)
            .toList()

        assertEquals("bv*$noAv1+ba/b", engine.selectors.single())
    }

    @Test
    fun `signed-in video fallback respects hardware reach when maxHeight is null or above reach`() = runTest {
        val fakeEngine = FakeYtDlpEngine().apply {
            registerMedia(
                url,
                MediaMetadata(
                    id = "vid",
                    title = "Sample",
                    uploader = "Channel",
                    durationSeconds = 120,
                    thumbnailUrl = null,
                    formats = listOf(
                        MediaFormat(
                            formatId = "313",
                            container = "webm",
                            width = 3840,
                            height = 2160,
                            hasVideo = true,
                            hasAudio = false,
                            fileSizeBytes = null,
                            url = "https://cdn.example/vp9-2160?n=solved",
                            videoCodec = "vp09.00.50.08",
                        ),
                        MediaFormat(
                            formatId = "248",
                            container = "webm",
                            width = 1920,
                            height = 1080,
                            hasVideo = true,
                            hasAudio = false,
                            fileSizeBytes = null,
                            url = "https://cdn.example/vp9-1080?n=solved",
                            videoCodec = "vp09.00.40.08",
                        ),
                        MediaFormat(
                            formatId = "251",
                            container = "webm",
                            width = null,
                            height = null,
                            hasVideo = false,
                            hasAudio = true,
                            fileSizeBytes = null,
                            url = "https://cdn.example/opus?n=solved",
                            audioCodec = "opus",
                        ),
                    ),
                ),
            )
        }
        val resolver = VideoResolver(fakeEngine, SkipSegmentSource { emptyList() }, VideoCodecSupport.Permissive)
        val pick = signedInVideo(resolver, fireTablet)

        assertEquals(1080, pick(item, null)?.height)
        assertEquals(1080, pick(item, 2160)?.height)
        assertEquals(2160, signedInVideo(resolver, codecs = null)(item, null)?.height)
    }
}
