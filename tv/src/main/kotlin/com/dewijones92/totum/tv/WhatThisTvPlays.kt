package com.dewijones92.totum.tv

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo.CodecProfileLevel
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.CodecSpecificDataUtil
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.mediacodec.MediaCodecInfo
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.CanPlay
import com.dewijones92.totum.playback.cast.control.DecodedBy
import com.dewijones92.totum.playback.cast.control.Hdr
import com.dewijones92.totum.video.PICTURE_HEIGHTS

@OptIn(UnstableApi::class)
internal class WhatThisTvPlays(private val context: Context) {
    private val kindsOfThisTv by lazy(::decodersOfThisTv)
    private val ours by lazy { OUR_SOUNDS.filterTo(mutableSetOf(), FfmpegLibrary::supportsFormat) }
    private val pictures by lazy {
        kindsOfThisTv.filter(MimeTypes::isVideo).flatMap { kind ->
            platformDecoders(kind).groupBy { it.by }.flatMap { (by, decoders) -> picturesOf(kind, by, decoders) }
        }
    }

    val kinds: Set<String> get() = kindsOfThisTv + ours

    @Volatile private var logged: CanPlay? = null

    fun now(): CanPlay = CanPlay(pictures, sounds(), hdr()).also {
        if (it == logged) return@also
        logged = it
        Diag.log(TAG, "dewidebug this TV says it plays ${it.onTheWire()} [own decoder=${FfmpegLibrary.getVersion()}]")
    }

    private fun picturesOf(kind: String, by: DecodedBy, decoders: List<MediaCodecInfo>): List<CanPlay.Picture> {
        val sizes = decoders.flatMap { decoder ->
            val bits = bitsOf(kind, decoder.profileLevels.map { it.profile })
            PICTURE_HEIGHTS.mapNotNull { height ->
                decoder.framesPerSecondAt(evenWidthFor(height), height)?.let { fps -> PictureSize(height, fps, bits) }
            }.ifEmpty { listOfNotNull(decoder.largest(bits)) }
        }
        return onlyWhatAdds(sizes).map { CanPlay.Picture(kind, by, it.height, it.fps, it.bits) }
    }

    private fun sounds(): List<CanPlay.Sound> {
        val out = AudioCapabilities.getCapabilities(context, ATTRIBUTES, null, emptyList())
        val passedOn = OUR_SOUNDS.mapNotNull { kind ->
            CHANNELS.firstOrNull { out.isPassthroughPlaybackSupported(sound(kind, it), ATTRIBUTES) }
                ?.let { CanPlay.Sound(kind, DecodedBy.PASSED_ON, it) }
        }
        val byAndroid = kindsOfThisTv.filter { MimeTypes.isAudio(it) && it !in ours }.flatMap { kind ->
            platformDecoders(kind).groupBy { it.by }.map { (by, decoders) ->
                val channels = decoders.maxOf { it.capabilities?.audioCapabilities?.maxInputChannelCount ?: 0 }
                CanPlay.Sound(kind, by, channels.takeIf { it > 0 })
            }
        }
        return passedOn + byAndroid + ours.map { CanPlay.Sound(it, DecodedBy.SOFTWARE) }
    }

    @Suppress("DEPRECATION")
    private fun hdr(): Set<Hdr>? = context.getSystemService(DisplayManager::class.java)
        .getDisplay(Display.DEFAULT_DISPLAY)?.hdrCapabilities?.supportedHdrTypes
        ?.let { types -> HDR.filterKeys { it in types }.values.toSet() }

    private fun platformDecoders(kind: String): List<MediaCodecInfo> = try {
        MediaCodecUtil.getDecoderInfos(kind, false, false)
    } catch (e: MediaCodecUtil.DecoderQueryException) {
        Diag.warn(TAG, "dewidebug this TV could not say how it decodes $kind", e)
        emptyList()
    }

    private fun sound(kind: String, channels: Int): Format =
        Format.Builder().setSampleMimeType(kind).setChannelCount(channels).setSampleRate(SAMPLE_RATE).build()

    private companion object {
        const val TAG = "tv-receiver"
        const val SAMPLE_RATE = 48_000
        val CHANNELS = listOf(8, 6, 2)
        val ATTRIBUTES: AudioAttributes =
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()

        @SuppressLint("InlinedApi")
        val HDR = mapOf(
            Display.HdrCapabilities.HDR_TYPE_HDR10 to Hdr.HDR10,
            Display.HdrCapabilities.HDR_TYPE_HDR10_PLUS to Hdr.HDR10_PLUS,
            Display.HdrCapabilities.HDR_TYPE_HLG to Hdr.HLG,
            Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION to Hdr.DOLBY_VISION,
        )
        val OUR_SOUNDS = listOf(
            MimeTypes.AUDIO_AC3,
            MimeTypes.AUDIO_E_AC3,
            MimeTypes.AUDIO_E_AC3_JOC,
            MimeTypes.AUDIO_TRUEHD,
            MimeTypes.AUDIO_DTS,
            MimeTypes.AUDIO_DTS_EXPRESS,
            MimeTypes.AUDIO_DTS_HD,
            MimeTypes.AUDIO_AAC,
            MimeTypes.AUDIO_MPEG,
            MimeTypes.AUDIO_MPEG_L1,
            MimeTypes.AUDIO_MPEG_L2,
            MimeTypes.AUDIO_VORBIS,
            MimeTypes.AUDIO_OPUS,
            MimeTypes.AUDIO_FLAC,
            MimeTypes.AUDIO_ALAC,
            MimeTypes.AUDIO_AMR_NB,
            MimeTypes.AUDIO_AMR_WB,
            MimeTypes.AUDIO_MLAW,
            MimeTypes.AUDIO_ALAW,
        )
    }
}

internal data class PictureSize(val height: Int, val fps: Int, val bits: Int)

internal fun onlyWhatAdds(sizes: List<PictureSize>): List<PictureSize> = sizes.distinct().let { all ->
    all.filterNot { one ->
        all.any { it != one && it.height >= one.height && it.fps >= one.fps && it.bits >= one.bits }
    }
}

@OptIn(UnstableApi::class)
internal val Format.bits: Int?
    get() {
        val kind = sampleMimeType?.takeIf { MimeTypes.isVideo(it) } ?: return null
        return colorInfo?.lumaBitdepth?.takeIf { it > 0 }
            ?: CodecSpecificDataUtil.getCodecProfileAndLevel(this)?.let { bitsOf(kind, listOf(it.first)) }
    }

internal fun bitsOf(kind: String, profiles: List<Int>): Int = when (kind) {
    MimeTypes.VIDEO_H265 -> TEN_BIT_HEVC
    MimeTypes.VIDEO_VP9 -> TEN_BIT_VP9
    MimeTypes.VIDEO_AV1 -> TEN_BIT_AV1
    MimeTypes.VIDEO_H264 -> TEN_BIT_AVC
    MimeTypes.VIDEO_DOLBY_VISION -> profiles.toSet()
    else -> emptySet()
}.let { ten -> if (profiles.any { it in ten }) TEN_BITS else EIGHT_BITS }

@OptIn(UnstableApi::class)
private val MediaCodecInfo.by: DecodedBy
    get() = if (hardwareAccelerated) DecodedBy.HARDWARE else DecodedBy.SOFTWARE

@OptIn(UnstableApi::class)
private fun MediaCodecInfo.largest(bits: Int): PictureSize? {
    val sizes = capabilities?.videoCapabilities ?: return null
    val height = sizes.supportedHeights.upper
    val width = runCatching { sizes.getSupportedWidthsFor(height).upper }.getOrNull() ?: return null
    return framesPerSecondAt(width, height)?.let { fps -> PictureSize(height, fps, bits) }
}

@OptIn(UnstableApi::class)
private fun MediaCodecInfo.framesPerSecondAt(width: Int, height: Int): Int? {
    val sizes = capabilities?.videoCapabilities?.takeIf { it.isSizeSupported(width, height) } ?: return null
    return runCatching { sizes.getSupportedFrameRatesFor(width, height).upper.toInt() }.getOrNull()
}

private const val TEN_BITS = 10
private const val EIGHT_BITS = 8

@SuppressLint("InlinedApi")
private val TEN_BIT_HEVC = setOf(
    CodecProfileLevel.HEVCProfileMain10,
    CodecProfileLevel.HEVCProfileMain10HDR10,
    CodecProfileLevel.HEVCProfileMain10HDR10Plus,
)

@SuppressLint("InlinedApi")
private val TEN_BIT_VP9 = setOf(
    CodecProfileLevel.VP9Profile2,
    CodecProfileLevel.VP9Profile3,
    CodecProfileLevel.VP9Profile2HDR,
    CodecProfileLevel.VP9Profile3HDR,
    CodecProfileLevel.VP9Profile2HDR10Plus,
    CodecProfileLevel.VP9Profile3HDR10Plus,
)

@SuppressLint("InlinedApi")
private val TEN_BIT_AV1 = setOf(
    CodecProfileLevel.AV1ProfileMain10,
    CodecProfileLevel.AV1ProfileMain10HDR10,
    CodecProfileLevel.AV1ProfileMain10HDR10Plus,
)

private val TEN_BIT_AVC = setOf(CodecProfileLevel.AVCProfileHigh10)
