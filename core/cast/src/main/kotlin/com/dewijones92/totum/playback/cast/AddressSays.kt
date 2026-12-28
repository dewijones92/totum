package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.pictureAt

/** What can be told of an item by its address alone. */
internal object AddressSays {
    private const val YOUTUBE_STREAMS = "googlevideo.com"
    private val MANIFEST_HINTS = listOf(".m3u8", ".mpd", "/manifest/")

    fun isYouTubes(url: String): Boolean = url.contains(YOUTUBE_STREAMS)

    class PictureVerdict(val mayCarry: Boolean, val why: String)

    fun whetherAPicture(uri: String): PictureVerdict {
        val picture = pictureAt(uri)
        val name = uri.substringBefore('?').substringBefore('#').substringAfterLast('/')
        return when {
            isYouTubes(uri) -> PictureVerdict(false, "a YouTube address that carries no picture")
            !uri.startsWith("http") -> PictureVerdict(true, "a file on the phone; its bytes will say ($name)")
            picture == Picture.NO -> PictureVerdict(false, "the file name says sound ($name)")
            picture == Picture.YES -> PictureVerdict(true, "the file name says video ($name)")
            else -> PictureVerdict(true, "the address names no file type ($name); its bytes will say")
        }
    }

    fun goesAsItIs(uri: String, separateAudio: String?, listening: Boolean): String? = when {
        MANIFEST_HINTS.any(uri::contains) -> "a live or adaptive manifest"
        listening -> null
        separateAudio == null && uri.contains("googlevideo.com") && !uri.contains("mime=audio") ->
            "a single muxed stream"
        else -> null
    }

    fun isAList(uri: String): Boolean =
        MANIFEST_HINTS.any(uri::contains) || HlsRelay.needs(uri) || LocalManifests.isLive(uri)
}
