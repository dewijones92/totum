package com.dewijones92.totum.video

import android.media.MediaCodecList
import android.media.MediaFormat
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.mimeType

fun tallestHeight(shows: (Int) -> Boolean): Int? = PICTURE_HEIGHTS.firstOrNull(shows)

fun MediaCodecList.tallestPicture(family: VideoCodecFamily): Int? = tallestHeight { height ->
    val format = MediaFormat.createVideoFormat(family.mimeType, height * WIDE / TALL, height)
    runCatching { findDecoderForFormat(format) != null }.getOrDefault(true)
}

private const val WIDE = 16
private const val TALL = 9
val PICTURE_HEIGHTS: List<Int> = listOf(2160, 1440, 1080, 720, 480)
