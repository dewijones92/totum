package com.dewijones92.totum.data.pictures

import com.dewijones92.totum.common.HttpUrl
import java.security.MessageDigest

@JvmInline
public value class PictureKey internal constructor(public val value: String)

public class PictureLink(public val url: String) {
    public val key: PictureKey = PictureKey(hashOf(pictureNameOf(url)).take(KEY_CHARS))
    public val linkHash: String = hashOf(url).take(LINK_CHARS)

    override fun equals(other: Any?): Boolean = other is PictureLink && other.url == url

    override fun hashCode(): Int = url.hashCode()

    override fun toString(): String = "picture ${key.value}"

    internal companion object {
        const val KEY_CHARS = 32
        const val LINK_CHARS = 16
    }
}

private fun pictureNameOf(url: String): String {
    val host = HttpUrl.parse(url)?.host?.lowercase() ?: return url
    if (!YOUTUBE_PICTURE_HOST.matches(host)) return url
    val video = YOUTUBE_PICTURE_PATH.find(url)?.groupValues?.get(1) ?: return url
    return "youtube-video-picture:$video"
}

private fun hashOf(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

private val YOUTUBE_PICTURE_HOST = Regex("""i\d*\.ytimg\.com|img\.youtube\.com""")
private val YOUTUBE_PICTURE_PATH = Regex("""^https?://[^/]+/vi(?:_webp)?/([A-Za-z0-9_-]{11})/""")
