package com.dewijones92.totum.common

private val YOUTUBE_THUMBNAIL_HOST = Regex("""i\d*\.ytimg\.com|img\.youtube\.com""")
private val YOUTUBE_THUMBNAIL_PATH = Regex("""^https?://[^/]+/vi(?:_webp)?/([A-Za-z0-9_-]{11})/""")
private val YOUTUBE_VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

public fun youTubeThumbnailUrl(videoId: String): HttpUrl? =
    videoId.takeIf { YOUTUBE_VIDEO_ID.matches(it) }?.let { HttpUrl.parse("https://i.ytimg.com/vi/$it/hqdefault.jpg") }

public fun youTubeThumbnailVideoId(url: String): String? {
    val host = HttpUrl.parse(url)?.host?.lowercase() ?: return null
    if (!YOUTUBE_THUMBNAIL_HOST.matches(host)) return null
    return YOUTUBE_THUMBNAIL_PATH.find(url)?.groupValues?.get(1)
}

public fun String.youTubeThumbnailFallback(): String? {
    val videoId = youTubeThumbnailVideoId(this) ?: return null
    val fallback = "https://i.ytimg.com/vi/$videoId/hqdefault.jpg"
    return fallback.takeUnless { it == this }
}

public fun HttpUrl.youTubeThumbnailFallback(): HttpUrl? =
    value.youTubeThumbnailFallback()?.let(HttpUrl::parse)
