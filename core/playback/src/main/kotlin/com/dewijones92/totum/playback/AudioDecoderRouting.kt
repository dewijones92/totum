package com.dewijones92.totum.playback

import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import com.dewijones92.totum.common.Diag
import io.github.anilbeesetti.nextlib.media3ext.ffdecoder.FfmpegLibrary

internal val FFMPEG_PREFERRED_AUDIO_MIME_TYPES: Set<String> = setOf(
    MimeTypes.AUDIO_AC3,
    MimeTypes.AUDIO_E_AC3,
    MimeTypes.AUDIO_E_AC3_JOC,
    MimeTypes.AUDIO_DTS,
    MimeTypes.AUDIO_DTS_HD,
    MimeTypes.AUDIO_TRUEHD,
)

@OptIn(markerClass = [UnstableApi::class])
@UnstableApi
internal fun ffmpegPreferredAudioSelector(
    delegate: MediaCodecSelector = MediaCodecSelector.DEFAULT,
    ffmpegSupports: (String) -> Boolean = ::safeFfmpegSupports,
): MediaCodecSelector = MediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
    if (mimeType !in FFMPEG_PREFERRED_AUDIO_MIME_TYPES) {
        delegate.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
    } else if (!requiresSecureDecoder && !requiresTunnelingDecoder && ffmpegSupports(mimeType)) {
        Diag.log(
            "playback",
            "dewidebug audio selector routing $mimeType to FfmpegAudioRenderer " +
                "[withheldFrom=MediaCodec secure=$requiresSecureDecoder tunneling=$requiresTunnelingDecoder]",
        )
        emptyList<MediaCodecInfo>()
    } else {
        val reason = when {
            requiresSecureDecoder -> "secure decoder required"
            requiresTunnelingDecoder -> "tunneling required"
            else -> "ffmpeg decoder unavailable"
        }
        Diag.log(
            "playback",
            "dewidebug audio selector keeping MediaCodec for $mimeType ($reason) " +
                "[secure=$requiresSecureDecoder tunneling=$requiresTunnelingDecoder]",
        )
        delegate.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
    }
}

@OptIn(markerClass = [UnstableApi::class])
@UnstableApi
internal fun safeFfmpegSupports(mimeType: String): Boolean =
    runCatching { FfmpegLibrary.supportsFormat(mimeType) }.getOrDefault(false)

@OptIn(markerClass = [UnstableApi::class])
@UnstableApi
internal fun safeFfmpegVersion(): String? =
    runCatching { if (FfmpegLibrary.isAvailable()) FfmpegLibrary.getVersion() else null }.getOrNull()

internal fun classifyDecoderKind(decoderName: String, platformKind: (String) -> String?): String = when {
    decoderName.startsWith("ffmpeg") -> "ffmpeg"
    else -> platformKind(decoderName) ?: "unknown"
}
