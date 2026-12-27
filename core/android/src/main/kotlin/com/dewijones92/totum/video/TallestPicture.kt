package com.dewijones92.totum.video

import android.media.MediaCodecList
import android.media.MediaFormat
import com.dewijones92.totum.domain.VideoCodecFamily

fun VideoCodecFamily.mimeType(): String = when (this) {
    VideoCodecFamily.AVC -> MediaFormat.MIMETYPE_VIDEO_AVC
    VideoCodecFamily.HEVC -> MediaFormat.MIMETYPE_VIDEO_HEVC
    VideoCodecFamily.VP9 -> MediaFormat.MIMETYPE_VIDEO_VP9
    VideoCodecFamily.VP8 -> MediaFormat.MIMETYPE_VIDEO_VP8
    VideoCodecFamily.AV1 -> AV1
}

fun tallestHeight(shows: (Int) -> Boolean): Int? = PROBE_HEIGHTS.firstOrNull(shows)

fun MediaCodecList.tallestPicture(family: VideoCodecFamily): Int? = tallestHeight { height ->
    val format = MediaFormat.createVideoFormat(family.mimeType(), height * WIDE / TALL, height)
    runCatching { findDecoderForFormat(format) != null }.getOrDefault(true)
}

private const val AV1 = "video/av01"
private const val WIDE = 16
private const val TALL = 9
private val PROBE_HEIGHTS = listOf(2160, 1440, 1080, 720, 480)
