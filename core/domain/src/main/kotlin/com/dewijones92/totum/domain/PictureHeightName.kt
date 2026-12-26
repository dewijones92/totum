package com.dewijones92.totum.domain

/**
 * The name people know a picture of this height by. A 1080p film whose black bars were cut off is 1040 lines high,
 * and is still a 1080p film. Only up to 5% below a standard height: an upright video is 1280 or 1920 lines high, and
 * must not be called 1440p or 2160p.
 */
public fun pictureHeightName(height: Int): String =
    "${STANDARD_HEIGHTS.firstOrNull { it >= height && height * WHOLE >= it * NEARLY } ?: height}p"

private val STANDARD_HEIGHTS = listOf(360, 480, 720, 1080, 1440, 2160)
private const val WHOLE = 100
private const val NEARLY = 95
