package com.dewijones92.totum.playback

import androidx.media3.common.PlaybackException
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecRenderer

internal data class DecoderFailure(
    val decoder: String?,
    val hardware: Boolean?,
    val profileLevels: List<Pair<Int, Int>>,
    val largest: Pair<Int, Int>?,
    val diagnostic: String?,
    val cause: String?,
) {
    val words: String
        get() = "decoder=${decoder ?: "none was found"}" +
            hardware?.let { if (it) " (hardware)" else " (software)" }.orEmpty() +
            " takes up to ${largest?.let { (width, height) -> "${width}x$height" } ?: "an unknown size"}" +
            " profile/level=[${highestLevels()}] diagnostic=${diagnostic ?: "none"} cause=${cause ?: "none"}"

    private fun highestLevels(): String = profileLevels.groupBy({ it.first }, { it.second }).entries
        .joinToString { (profile, levels) -> "$profile/${levels.max()}" }
        .ifEmpty { "none declared" }
}

@UnstableApi
internal fun PlaybackException.decoderFailure(): DecoderFailure? {
    val failed = generateSequence<Throwable>(this) { it.cause }.take(DEEPEST)
        .filterIsInstance<MediaCodecRenderer.DecoderInitializationException>().firstOrNull() ?: return null
    val info = failed.codecInfo
    return DecoderFailure(
        decoder = info?.name,
        hardware = info?.hardwareAccelerated,
        profileLevels = info?.profileLevels?.map { it.profile to it.level }.orEmpty(),
        largest = info?.largest(),
        diagnostic = failed.diagnosticInfo,
        cause = failed.cause?.let { "${it.javaClass.simpleName}: ${it.message}" },
    )
}

@UnstableApi
private fun MediaCodecInfo.largest(): Pair<Int, Int>? =
    capabilities?.videoCapabilities?.let { it.supportedWidths.upper to it.supportedHeights.upper }

private const val DEEPEST = 6
