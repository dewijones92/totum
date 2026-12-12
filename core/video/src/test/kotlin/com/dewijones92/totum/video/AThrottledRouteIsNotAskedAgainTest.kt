package com.dewijones92.totum.video

import com.dewijones92.totum.common.FirstUses
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.ThrottleLedger
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.player.PlayableFormat
import com.dewijones92.totum.innertube.player.PlayerDetails
import com.dewijones92.totum.innertube.player.PlayerResult
import com.dewijones92.totum.innertube.player.StreamingData
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class AThrottledRouteIsNotAskedAgainTest {

    private val source = SourceId("s")
    private val url = HttpUrl.of("https://www.youtube.com/watch?v=$VIDEO")
    private val otherUrl = HttpUrl.of("https://www.youtube.com/watch?v=$OTHER")
    private var nowMs = 1_000_000L
    private val ledger = ThrottleLedger { nowMs }
    private var linkKbps: Int? = 67_251
    private val signedInAsks = mutableListOf<String>()
    private val extractions = mutableListOf<String>()

    private fun tvStreams(videoId: String) = PlayerResult.Success(
        streaming = StreamingData(
            formats = listOf(
                PlayableFormat(137, "video/mp4; codecs=\"avc1.640028\"", 1080, 2_000_000, HttpUrl.of(tvVideo(videoId))),
                PlayableFormat(140, "audio/mp4; codecs=\"mp4a.40.2\"", null, 130_000, HttpUrl.of(tvAudio(videoId))),
            ),
        ),
    )

    private fun sabrCapable() = PlayerResult.Success(
        streaming = StreamingData(
            formats = listOf(
                PlayableFormat(
                    itag = 251,
                    mimeType = "audio/webm; codecs=\"opus\"",
                    height = null,
                    bitrate = 130_000,
                    url = null,
                    lastModified = 1_700_000_000_000_000,
                    xtags = "acont=original:lang=en",
                ),
            ),
            serverAbrStreamingUrl = HttpUrl.of("https://rr1.test/videoplayback/sabr"),
            ustreamerConfig = byteArrayOf(1, 2, 3),
        ),
        details = PlayerDetails(
            videoId = VIDEO,
            title = FROM_SABR,
            author = null,
            channelId = null,
            lengthSeconds = 3600,
            thumbnailUrl = null,
            description = null,
        ),
    )

    private val streams = object : PlayerStreams {
        override suspend fun playerFor(videoId: String): PlayerResult.Success? = sabrCapable()

        override suspend fun signedInFor(videoId: String, describe: Boolean): PlayerResult.Success? {
            signedInAsks += videoId
            return tvStreams(videoId)
        }
    }

    private inner class Engine : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl): ExtractionResult {
            val id = url.value.substringAfter("v=")
            extractions += id
            return ExtractionResult.Success(
                MediaMetadata(
                    id = id,
                    title = FROM_EXTRACTION,
                    uploader = null,
                    durationSeconds = 3600,
                    thumbnailUrl = null,
                    formats = listOf(
                        MediaFormat("18", "mp4", 640, 360, true, true, null, extracted(id), "avc1", "mp4a"),
                    ),
                ),
            )
        }
    }

    private fun resolver() = VideoResolver(
        engine = Engine(),
        skipSegments = SkipSegmentSource { emptyList() },
        playerStreams = streams,
        now = { nowMs },
        throttles = ledger,
        linkKbps = { linkKbps },
    )

    @Test
    fun `after the TV client's stream is throttled the next resolve goes through extraction and not the TV client`() =
        runTest {
            val resolver = resolver()
            val first = resolver.resolve(url, source, asked = "play")
            assertTrue(
                "the control: it starts on the signed-in TV client",
                "c=TVHTML5" in first?.audioOnlyUrl?.value.orEmpty(),
            )

            ledger.report(tvAudio(VIDEO), 40_000)
            resolver.forget(url)
            val second = resolver.resolve(url, source, asked = "stall rescue")

            assertEquals(
                "the rescue went back to the client whose ranges were dripping (report 20261211T190737)",
                extracted(VIDEO),
                second?.item?.mediaUrl?.value,
            )
            assertEquals("the TV client was asked once, for the first play only", listOf(VIDEO), signedInAsks)
        }

    @Test
    fun `a second throttle, on the new route, goes to SABR`() = runTest {
        val resolver = resolver()
        resolver.resolve(url, source, asked = "play")
        ledger.report(tvAudio(VIDEO), 40_000)
        resolver.forget(url)
        resolver.resolve(url, source, asked = "stall rescue")
        ledger.report(extracted(VIDEO), 30_000)
        resolver.forget(url)

        val third = resolver.resolve(url, source, asked = "stall rescue")

        assertEquals(
            "both URL routes throttled, so the capped but free-flowing SABR route",
            FROM_SABR,
            third?.item?.title,
        )
        assertEquals("the extraction was not repeated either", listOf(VIDEO), extractions)
    }

    @Test
    fun `when every route has been throttled it gives up rather than going round again`() = runTest {
        val resolver = resolver()
        resolver.resolve(url, source, asked = "play")
        ledger.report(tvAudio(VIDEO), 40_000)
        resolver.forget(url)
        resolver.resolve(url, source, asked = "stall rescue")
        ledger.report(extracted(VIDEO), 30_000)
        resolver.forget(url)
        resolver.resolve(url, source, asked = "stall rescue")
        resolver.sabrStalled(com.dewijones92.totum.domain.MediaItemId(VIDEO))
        resolver.forget(url)

        val fourth = resolver.resolve(url, source, asked = "stall rescue")

        assertNull("every route was throttled or stalled, so there is nothing honest left to hand back", fourth)
        assertEquals(listOf(VIDEO), extractions)
        assertEquals(listOf(VIDEO), signedInAsks)
    }

    @Test
    fun `the memory is per item, another video still starts on the TV client`() = runTest {
        val resolver = resolver()
        resolver.resolve(url, source, asked = "play")
        ledger.report(tvAudio(VIDEO), 40_000)

        val other = resolver.resolve(otherUrl, source, asked = "play")

        assertTrue("the other video was not penalised", "c=TVHTML5" in other?.audioOnlyUrl?.value.orEmpty())
        assertEquals(listOf(VIDEO, OTHER), signedInAsks)
    }

    @Test
    fun `a drip on a link that is not fast is the network, not the route`() = runTest {
        linkKbps = 800
        val resolver = resolver()
        resolver.resolve(url, source, asked = "play")
        ledger.report(tvAudio(VIDEO), 40_000)
        resolver.forget(url)

        val again = resolver.resolve(url, source, asked = "stall rescue")

        assertNotNull(again)
        assertTrue(
            "a slow link says nothing about the TV client",
            "c=TVHTML5" in again?.audioOnlyUrl?.value.orEmpty(),
        )
        assertEquals(listOf(VIDEO, VIDEO), signedInAsks)
    }

    @Test
    fun `the route is tried again after a quarter of an hour`() = runTest {
        val resolver = resolver()
        resolver.resolve(url, source, asked = "play")
        ledger.report(tvAudio(VIDEO), 40_000)
        resolver.forget(url)
        nowMs += 16 * 60_000L

        val later = resolver.resolve(url, source, asked = "play")

        assertTrue(
            "a throttle is about now, not for ever",
            "c=TVHTML5" in later?.audioOnlyUrl?.value.orEmpty(),
        )
    }

    @Test
    fun `the first rescue that chooses another route is proved in the next report`() = runTest {
        FirstUses.configure(true, "", FirstUses.InMemory(), clockMs = { nowMs })
        val resolver = resolver()
        resolver.resolve(url, source, asked = "play")
        ledger.report(tvAudio(VIDEO), 40_000)
        resolver.forget(url)

        resolver.resolve(url, source, asked = "stall rescue")

        val report = FirstUses.report().getValue("firstUses")
        assertTrue(report, report.startsWith("THROTTLE_ROUTE_CHANGED at "))
        assertTrue(report, "item=$VIDEO" in report && "yt-dlp extraction" in report)
    }

    @Test
    fun `the first give-up after every route was held back is proved in the next report`() = runTest {
        FirstUses.configure(true, "", FirstUses.InMemory(), clockMs = { nowMs })
        val resolver = resolver()
        resolver.resolve(url, source, asked = "play")
        ledger.report(tvAudio(VIDEO), 40_000)
        resolver.forget(url)
        resolver.resolve(url, source, asked = "stall rescue")
        ledger.report(extracted(VIDEO), 30_000)
        resolver.forget(url)
        resolver.resolve(url, source, asked = "stall rescue")
        resolver.sabrStalled(com.dewijones92.totum.domain.MediaItemId(VIDEO))
        resolver.forget(url)

        resolver.resolve(url, source, asked = "stall rescue")

        val report = FirstUses.report().getValue("firstUses")
        assertTrue(report, "THROTTLE_GAVE_UP at " in report)
        assertTrue(report, "SABR stalled on it earlier this session" in report)
    }

    @Before
    fun noFirstUsesLeftOver() = FirstUses.resetForTest()

    @After
    fun tidyFirstUses() = FirstUses.resetForTest()

    private fun tvVideo(id: String) = "$TV?id=$id-v&expire=1900000000&c=TVHTML5&itag=137&n=solved"

    private fun tvAudio(id: String) = "$TV?id=$id-a&expire=1900000000&c=TVHTML5&itag=140&n=solved"

    private fun extracted(id: String) = "$WEB?id=$id-x&expire=1900000100&c=WEB_EMBEDDED_PLAYER&n=solved"

    private companion object {
        const val VIDEO = "dQw4w9WgXcQ"
        const val OTHER = "9bZkp7q19f0"
        const val TV = "https://rr1.test/videoplayback"
        const val WEB = "https://rr2.test/videoplayback"
        const val FROM_SABR = "from sabr"
        const val FROM_EXTRACTION = "from extraction"
    }
}
