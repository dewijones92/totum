package com.dewijones92.totum.tv

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.video.mimeType
import com.dewijones92.totum.video.tallestHeight

internal class PictureDecoder(
    val family: VideoCodecFamily,
    val name: String,
    val hardware: Boolean,
    val shows: (width: Int, height: Int) -> Boolean,
) {
    val tallest: Int? by lazy { tallestHeight { height -> shows(evenWidthFor(height), height) } }

    private fun evenWidthFor(height: Int): Int = (height * WIDE / TALL).let { it + it % 2 }

    private companion object {
        const val WIDE = 16
        const val TALL = 9
    }
}

internal fun picturesPlayedWell(decoders: List<PictureDecoder>): String = VideoCodecFamily.entries
    .mapNotNull { family ->
        decoders.filter { it.family == family && it.hardware }.mapNotNull { it.tallest }.maxOrNull()
            ?.let { "${family.name}:$it" }
    }
    .ifEmpty { listOf("${VideoCodecFamily.AVC.name}:$WITHOUT_HARDWARE") }
    .joinToString("+")

@OptIn(UnstableApi::class)
internal fun pictureDecodersOfThisTv(): List<PictureDecoder> = VideoCodecFamily.entries.flatMap { family ->
    try {
        MediaCodecUtil.getDecoderInfos(family.mimeType(), false, false).map { decoder ->
            val video = decoder.capabilities?.videoCapabilities
            PictureDecoder(family, decoder.name, decoder.hardwareAccelerated) { width, height ->
                video?.isSizeSupported(width, height) == true
            }
        }
    } catch (e: MediaCodecUtil.DecoderQueryException) {
        Diag.warn(TAG, "dewidebug this TV could not say how it decodes ${family.name}", e)
        emptyList()
    }
}

internal fun describe(decoders: List<PictureDecoder>): String = decoders.joinToString {
    "${it.family.name}≤${it.tallest ?: 0}p ${if (it.hardware) "hardware" else "software"} (${it.name})"
}

private const val TAG = "tv-receiver"
private const val WITHOUT_HARDWARE = 480
