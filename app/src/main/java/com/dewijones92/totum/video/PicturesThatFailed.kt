package com.dewijones92.totum.video

import com.dewijones92.totum.domain.PictureRung
import com.dewijones92.totum.domain.VideoCodecFamily

/** The pictures of the item that plays that a decoder here failed on, until an item is started anew. */
internal class PicturesThatFailed {

    private data class Tried(val rung: PictureRung, val codec: VideoCodecFamily?)

    private var item: String? = null
    private var tried: Set<Tried> = emptySet()

    fun forget() {
        item = null
        tried = emptySet()
    }

    /**
     * Leaves [quality] of [mediaId] out from here on. False once [OTHER_PICTURES] were shown instead of the first one:
     * each costs a second or two in which nothing plays.
     */
    fun leaveOut(mediaId: String, quality: VideoQuality): Boolean {
        if (item != mediaId) forget()
        item = mediaId
        val shown = tried.size
        tried = tried + quality.asTried()
        return shown < OTHER_PICTURES
    }

    /** What [offered] still has to show, with another codec at the same height where the first one failed. */
    fun leftOf(mediaId: String, offered: List<VideoQuality>): List<VideoQuality> =
        if (item != mediaId) offered else offered.mapNotNull(::withoutWhatFailed)

    private fun withoutWhatFailed(quality: VideoQuality): VideoQuality? {
        val otherCodecs = quality.alternates.filterNot(::isOut)
        val slower = quality.lowerFrameRates.filterNot(::isOut)
        val best = quality.takeUnless(::isOut) ?: (otherCodecs + slower).firstOrNull() ?: return null
        return best.copy(alternates = otherCodecs - best, lowerFrameRates = slower - best)
    }

    private fun isOut(quality: VideoQuality) = quality.asTried() in tried

    private fun VideoQuality.asTried() = Tried(rung, VideoCodecFamily.of(decodedAs))

    private companion object {
        const val OTHER_PICTURES = 3
    }
}
