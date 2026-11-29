package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(UnstableApi::class)
class AudioDecoderRoutingTest {

    private fun fakeCodec(name: String, mimeType: String): MediaCodecInfo = MediaCodecInfo.newInstance(
        name,
        mimeType,
        mimeType,
        null,
        false,
        false,
        false,
        false,
        false,
    )

    private val platformCodecs = MediaCodecSelector { mimeType, _, _ ->
        listOf(fakeCodec("c2.platform.$mimeType", mimeType))
    }

    @Test
    fun `Dolby and DTS audio formats are withheld from MediaCodec when FFmpeg supports them`() {
        val selector = ffmpegPreferredAudioSelector(
            delegate = platformCodecs,
            ffmpegSupports = { true },
        )

        listOf(
            MimeTypes.AUDIO_AC3,
            MimeTypes.AUDIO_E_AC3,
            MimeTypes.AUDIO_E_AC3_JOC,
            MimeTypes.AUDIO_DTS,
            MimeTypes.AUDIO_DTS_HD,
            MimeTypes.AUDIO_TRUEHD,
        ).forEach { mimeType ->
            val infos = selector.getDecoderInfos(mimeType, false, false)
            assertTrue("expected $mimeType to be routed away from MediaCodec, got $infos", infos.isEmpty())
        }
    }

    @Test
    fun `AAC, Opus, MP3, Vorbis and FLAC stay on MediaCodec`() {
        val selector = ffmpegPreferredAudioSelector(
            delegate = platformCodecs,
            ffmpegSupports = { true },
        )

        listOf(
            MimeTypes.AUDIO_AAC,
            MimeTypes.AUDIO_OPUS,
            MimeTypes.AUDIO_MPEG,
            MimeTypes.AUDIO_VORBIS,
            MimeTypes.AUDIO_FLAC,
        ).forEach { mimeType ->
            val infos = selector.getDecoderInfos(mimeType, false, false)
            assertEquals(mimeType, listOf("c2.platform.$mimeType"), infos.map { it.name })
        }
    }

    @Test
    fun `video formats stay on MediaCodec`() {
        val selector = ffmpegPreferredAudioSelector(
            delegate = platformCodecs,
            ffmpegSupports = { true },
        )

        listOf(
            MimeTypes.VIDEO_H265,
            MimeTypes.VIDEO_H264,
            MimeTypes.VIDEO_AV1,
            MimeTypes.VIDEO_VP9,
        ).forEach { mimeType ->
            val infos = selector.getDecoderInfos(mimeType, false, false)
            assertEquals(mimeType, listOf("c2.platform.$mimeType"), infos.map { it.name })
        }
    }

    @Test
    fun `Dolby and DTS fall back to MediaCodec when FFmpeg is unavailable`() {
        val selector = ffmpegPreferredAudioSelector(
            delegate = platformCodecs,
            ffmpegSupports = { false },
        )

        listOf(
            MimeTypes.AUDIO_AC3,
            MimeTypes.AUDIO_E_AC3,
            MimeTypes.AUDIO_E_AC3_JOC,
            MimeTypes.AUDIO_DTS,
            MimeTypes.AUDIO_DTS_HD,
            MimeTypes.AUDIO_TRUEHD,
        ).forEach { mimeType ->
            val infos = selector.getDecoderInfos(mimeType, false, false)
            assertEquals(mimeType, listOf("c2.platform.$mimeType"), infos.map { it.name })
        }
    }

    @Test
    fun `default FFmpeg probe falls back cleanly to MediaCodec when native libraries are absent on JVM`() {
        val selector = ffmpegPreferredAudioSelector(delegate = platformCodecs)

        val infos = selector.getDecoderInfos(MimeTypes.AUDIO_E_AC3, false, false)

        assertEquals(listOf("c2.platform.${MimeTypes.AUDIO_E_AC3}"), infos.map { it.name })
    }

    @Test
    fun `secure and tunneled requests stay on MediaCodec even for Dolby and DTS`() {
        val selector = ffmpegPreferredAudioSelector(
            delegate = platformCodecs,
            ffmpegSupports = { true },
        )

        assertEquals(
            listOf("c2.platform.${MimeTypes.AUDIO_E_AC3}"),
            selector.getDecoderInfos(MimeTypes.AUDIO_E_AC3, true, false).map { it.name },
        )
        assertEquals(
            listOf("c2.platform.${MimeTypes.AUDIO_E_AC3}"),
            selector.getDecoderInfos(MimeTypes.AUDIO_E_AC3, false, true).map { it.name },
        )
    }

    @Test
    fun `FFmpeg decoder names are classified as ffmpeg while platform decoders use platform metadata`() {
        assertEquals("ffmpeg", classifyDecoderKind("ffmpeg7.1.1-eac3") { "software" })
        assertEquals("hardware", classifyDecoderKind("c2.exynos.hevc.decoder") { "hardware" })
        assertEquals("software", classifyDecoderKind("c2.android.aac.decoder") { "software" })
        assertEquals("unknown", classifyDecoderKind("c2.unknown.decoder") { null })
    }
}
