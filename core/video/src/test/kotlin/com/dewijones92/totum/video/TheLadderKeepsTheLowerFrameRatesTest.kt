package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.PictureCeiling
import com.dewijones92.totum.innertube.player.PlayableFormat
import com.dewijones92.totum.innertube.player.StreamingData
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TheLadderKeepsTheLowerFrameRatesTest {

    private fun ytVideo(height: Int, codec: String, fps: Int?) = MediaFormat(
        formatId = "$codec-$height-${fps ?: "x"}",
        container = "mp4",
        width = height * 16 / 9,
        height = height,
        hasVideo = true,
        hasAudio = false,
        fileSizeBytes = height.toLong(),
        url = "https://example.com/$codec-$height-${fps ?: "x"}",
        videoCodec = codec,
        audioCodec = null,
        fps = fps,
    )

    private val ytAudio = MediaFormat(
        formatId = "audio",
        container = "m4a",
        width = null,
        height = null,
        hasVideo = false,
        hasAudio = true,
        fileSizeBytes = 1_000,
        url = "https://example.com/audio",
        videoCodec = null,
        audioCodec = "mp4a.40.2",
    )

    private fun metadata(vararg formats: MediaFormat) = MediaMetadata(
        id = "v",
        title = "v",
        uploader = null,
        durationSeconds = 60,
        thumbnailUrl = null,
        formats = formats.toList(),
    )

    @Test
    fun `the yt-dlp ladder keeps the 30 frame stream of a 60 frame height as its lower frame rate rung`() {
        val ladder = metadata(
            ytVideo(1080, "avc1.640028", 60),
            ytVideo(1080, "avc1.64001f", 30),
            ytVideo(720, "avc1.64001f", 30),
            ytAudio,
        ).videoQualities()

        val top = ladder.first { it.height == 1080 }

        assertEquals(listOf(60, 30), top.frameRateRungs.map { it.fps })
        assertEquals(1080, top.lowerFrameRates.single().height)
        assertEquals(30, top.lowerFrameRates.single().fps)
        assertTrue(ladder.first { it.height == 720 }.lowerFrameRates.isEmpty())
    }

    @Test
    fun `a stream with no stated frame rate has no lower rungs`() {
        val ladder = metadata(
            ytVideo(1080, "avc1.640028", null),
            ytVideo(1080, "avc1.64001f", 30),
            ytAudio
        ).videoQualities()

        assertTrue(ladder.first { it.height == 1080 }.lowerFrameRates.isEmpty())
    }

    @Test
    fun `a 1080p60 ladder under a 30 frame ceiling plays the 30 frame stream at the same height`() {
        val ladder = metadata(
            ytVideo(1080, "avc1.640028", 60),
            ytVideo(1080, "avc1.64001f", 30),
            ytVideo(720, "avc1.64001f", 30),
            ytAudio,
        ).videoQualities()

        assertEquals(60, ladder.first { it.height == 1080 }.fps)

        val picked = StreamChoices().qualityFrom(ladder, cap = Int.MAX_VALUE, ceiling = PictureCeiling(1080, 30))

        assertEquals(1080, picked?.height)
        assertEquals(30, picked?.fps)
    }

    @Test
    fun `the signed-in ladder carries the frame rate and the lower frame rate rungs`() {
        fun format(itag: Int, mime: String, height: Int?, fps: Int?, bitrate: Long) = PlayableFormat(
            itag = itag,
            mimeType = mime,
            height = height,
            width = height?.let { it * 16 / 9 },
            bitrate = bitrate,
            url = HttpUrl.of("https://x.test/videoplayback?itag=$itag"),
            fps = fps,
        )
        val streams = StreamingData(
            formats = listOf(
                format(299, "video/mp4; codecs=\"avc1.64002a\"", 1080, 60, 6_000_000),
                format(137, "video/mp4; codecs=\"avc1.640028\"", 1080, 30, 4_000_000),
                format(251, "audio/webm; codecs=\"opus\"", null, null, 160_000),
            ),
        )

        val top = streams.videoQualities().first { it.height == 1080 }

        assertEquals(60, top.fps)
        assertEquals(listOf(30), top.lowerFrameRates.map { it.fps })
        assertEquals(137, top.lowerFrameRates.single().videoUrl.value.substringAfter("itag=").toInt())
    }

    @Test
    fun `a ceiling leaves the ladder with no frame rate information at the plain height pick`() {
        val ladder = metadata(
            ytVideo(1080, "avc1.640028", null),
            ytVideo(720, "avc1.64001f", null),
            ytAudio
        ).videoQualities()

        val picked = StreamChoices().qualityFrom(ladder, cap = Int.MAX_VALUE, ceiling = PictureCeiling(720, 30))

        assertEquals(720, picked?.height)
        assertNull(picked?.fps)
    }
}
