package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.innertube.player.PlayableFormat
import com.dewijones92.totum.innertube.player.StreamingData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ALiveManifestOffersItsRenditionsAsQualitiesTest {

    private val manifest = HttpUrl.of("http://127.0.0.1:8766/live/abc.mpd")

    private fun video(itag: Int, mime: String, height: Int, fps: Int, bitrate: Long) = PlayableFormat(
        itag = itag,
        mimeType = mime,
        height = height,
        width = height * 16 / 9,
        bitrate = bitrate,
        url = HttpUrl.of("https://x.test/videoplayback?live=1&itag=$itag"),
        fps = fps,
    )

    private val vp9 = "video/webm; codecs=\"vp09.00.40.08\""
    private val avc = "video/mp4; codecs=\"avc1.640028\""
    private val audio = PlayableFormat(
        itag = 140,
        mimeType = "audio/mp4; codecs=\"mp4a.40.2\"",
        height = null,
        bitrate = 128_000,
        url = HttpUrl.of("https://x.test/videoplayback?live=1&itag=140"),
    )

    private val ladder = listOf(
        video(299, avc, 1080, 60, 6_000_000),
        video(303, vp9, 1080, 60, 4_800_000),
        video(298, avc, 720, 60, 3_000_000),
        video(302, vp9, 720, 60, 2_400_000),
        video(135, avc, 480, 30, 1_000_000),
        video(244, vp9, 480, 30, 800_000),
        video(134, avc, 360, 30, 600_000),
        video(133, avc, 240, 30, 300_000),
        audio,
    )

    @Test
    fun `a live manifest lists each of its video renditions with its frame rate, best first`() {
        val live = StreamingData(formats = ladder, liveManifestUrl = manifest)

        val rungs = live.videoQualities().map { it.rung.text }

        assertEquals(listOf("1080p60", "720p60", "480p30", "360p30", "240p30"), rungs)
    }

    @Test
    fun `every live rendition plays the one manifest and is pinned inside it`() {
        val live = StreamingData(formats = ladder, liveManifestUrl = manifest)

        val qualities = live.videoQualities()

        assertTrue(qualities.all { it.videoUrl == manifest && it.audioUrl == null && it.fromManifest })
        assertTrue(qualities.all { it.label.startsWith("🔴") })
        assertEquals(listOf("1080", "720", "480", "360", "240"), qualities.map { it.id })
    }

    @Test
    fun `a height offered at two frame rates keeps the slower one as its lower frame rate`() {
        val live = StreamingData(
            formats = listOf(video(303, vp9, 1080, 60, 4_800_000), video(248, vp9, 1080, 30, 2_800_000), audio),
            liveManifestUrl = manifest,
        )

        val top = live.videoQualities().single()

        assertEquals("1080p60", top.rung.text)
        assertEquals(listOf("1080p60", "1080p30"), top.frameRateRungs.map { it.rung.text })
    }

    @Test
    fun `a rendition the phone cannot decode is not offered`() {
        val noVp9 = VideoCodecSupport { codec, _, _ -> codec?.startsWith("vp09") != true }
        val live = StreamingData(formats = ladder, liveManifestUrl = manifest)

        val heights = live.videoQualities(support = noVp9).map { it.height }

        assertEquals(listOf(1080, 720, 480, 360, 240), heights)
        assertTrue(live.videoQualities(support = noVp9).all { it.manifestCodec?.startsWith("avc1") == true })
    }

    @Test
    fun `a live manifest with no known renditions is still the one live quality`() {
        val live = StreamingData(formats = listOf(audio), liveManifestUrl = manifest)

        val only = live.videoQualities().single()

        assertEquals("🔴 Live", only.label)
        assertEquals(false, only.fromManifest)
    }
}
