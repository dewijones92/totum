package com.dewijones92.totum.video

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.videoWordsOf

/**
 * Whether this device can actually decode a given video stream.
 *
 * This exists because of a real failure: above 1080p, YouTube publishes only
 * video-only VP9/AV1 streams, and the quality ladder used to offer whichever
 * format happened to come first at each height. On a device without a decoder for
 * that codec (or without one that reaches those dimensions), selecting the quality
 * simply failed to play. Offering a quality the device cannot decode is the bug;
 * this is how the ladder finds out.
 */
public fun interface VideoCodecSupport {

    /** True if a decoder exists for [codec] at [width] x [height]. */
    public fun canDecode(codec: String?, width: Int?, height: Int?): Boolean

    /**
     * Whether that decoder is hardware. Defaults to false, which keeps the conservative
     * codec order for anything that cannot answer — a *software* AV1 decode is far worse
     * than hardware AVC, so preferring the efficient codec is only right when the silicon
     * is doing the work.
     */
    public fun isHardware(codec: String?, width: Int?, height: Int?): Boolean = false

    public fun preference(codec: String?, width: Int?, height: Int?): Int =
        codec.codecPreference(isHardware(codec, width, height))

    public val screen: String get() = "phone"

    public companion object {
        /** Assumes everything decodes — for tests and previews. */
        public val Permissive: VideoCodecSupport = VideoCodecSupport { _, _, _ -> true }
    }
}

/**
 * Preference between codecs decodable at the same height.
 *
 * **Hardware first, then fewest bytes.** This used to prefer AVC unconditionally, on the
 * reasoning that it is the most likely to be hardware-accelerated. That cost real
 * playback: for one 1080p video the AVC stream is 1328 kbps against AV1's 853 — 36% more
 * bytes for the same picture — and with YouTube throttling the connection to near
 * playback rate, those bytes were the difference between playing and stalling.
 *
 * When the device decodes it in hardware, the efficient codec wins. When it does not, the
 * old order stands, because software AV1 is worse than hardware AVC in every way.
 */
internal fun String?.codecPreference(hardware: Boolean = false): Int {
    val rank = when (VideoCodecFamily.of(this)) {
        VideoCodecFamily.AV1 -> if (hardware) FIRST else LAST
        VideoCodecFamily.VP9 -> SECOND
        VideoCodecFamily.HEVC -> THIRD
        VideoCodecFamily.AVC -> if (hardware) LAST else FIRST
        VideoCodecFamily.VP8, null -> return UNKNOWN
    }
    // Anything in hardware beats anything that is not, whatever the codec.
    return if (hardware) rank else SOFTWARE_PENALTY + rank
}

fun VideoCodecSupport.codecsToAvoid(height: Int?): List<String> {
    val width = height?.let { it * WIDE / TALL }
    return VideoCodecFamily.entries.filter { family -> !usable(family, width, height) }.flatMap { it.prefixes }
}

private fun VideoCodecSupport.usable(family: VideoCodecFamily, width: Int?, height: Int?): Boolean {
    val probe = family.prefixes.first()
    if (!canDecode(probe, width, height)) return false
    if (family == VideoCodecFamily.AV1) return isHardware(probe, width, height)
    val hwReach = hardwareReach(probe) ?: return true
    return height == null || height <= hwReach
}

private val HEIGHT_LADDER = listOf(4320, 2160, 1440, 1080, 720, 480, 360, 240, 144)

/** YouTube publishes nothing in HEVC, and nothing in AVC above 1080p, so neither makes a taller download playable. */
private fun familiesPublishedAt(height: Int): List<VideoCodecFamily> =
    listOf(VideoCodecFamily.AVC, VideoCodecFamily.VP9, VideoCodecFamily.AV1)
        .filterNot { it == VideoCodecFamily.AVC && height > TALLEST_AVC }

fun VideoCodecSupport.hardwareReach(codec: String): Int? = HEIGHT_LADDER.firstOrNull { height ->
    val width = height * WIDE / TALL
    canDecode(codec, width, height) && isHardware(codec, width, height)
}

fun VideoCodecSupport.usableForDownload(codec: String?, width: Int?, height: Int?): Boolean {
    val family = VideoCodecFamily.of(codec) ?: return canDecode(codec, width, height)
    return canDecode(codec, width, height) && usable(family, width, height)
}

fun VideoCodecSupport.reach(family: VideoCodecFamily): Int? = reach(family.prefixes.first())

fun VideoCodecSupport.reach(codec: String): Int? =
    hardwareReach(codec) ?: HEIGHT_LADDER.firstOrNull { height -> canDecode(codec, height * WIDE / TALL, height) }

data class PictureLimit(val words: String, val width: Int, val height: Int, val reach: Int?)

fun VideoCodecSupport.limitOn(codec: String?, width: Int?, height: Int?): PictureLimit? {
    if (codec == null || width == null || height == null) return null
    val words = videoWordsOf(codec) ?: return null
    return if (canDecode(codec, width, height)) null else PictureLimit(words, width, height, reach(codec))
}

fun VideoCodecSupport.bestHeight(): Int? {
    val top = HEIGHT_LADDER.firstOrNull { height ->
        familiesPublishedAt(height).any { family -> usable(family, height * WIDE / TALL, height) }
    }
    return top?.takeUnless { it == HEIGHT_LADDER.first() }
}

/** Whether some decoder takes a YouTube picture this tall, in software too: [bestHeight] is what is decoded well. */
fun VideoCodecSupport.decodesAtAll(height: Int): Boolean =
    familiesPublishedAt(height).any { canDecode(it.prefixes.first(), height * WIDE / TALL, height) }

private const val TALLEST_AVC = 1080
private const val WIDE = 16
private const val TALL = 9
private const val FIRST = 0
private const val SECOND = 1
private const val THIRD = 2
private const val LAST = 3

/** Anything in hardware beats anything that is not, whatever the codec. */
private const val SOFTWARE_PENALTY = 10
private const val UNKNOWN = Int.MAX_VALUE

public class CastAwareCodecSupport(
    private val phone: VideoCodecSupport,
    private val tv: () -> CastScreen?,
) : VideoCodecSupport {
    override fun canDecode(codec: String?, width: Int?, height: Int?): Boolean =
        tv()?.canDecode(codec, height) ?: phone.canDecode(codec, width, height)

    override fun isHardware(codec: String?, width: Int?, height: Int?): Boolean =
        tv()?.canDecode(codec, height) ?: phone.isHardware(codec, width, height)

    override fun preference(codec: String?, width: Int?, height: Int?): Int =
        tv()?.preference(codec) ?: phone.preference(codec, width, height)

    override val screen: String get() = tv()?.let { "tv:${it.model}" } ?: phone.screen
}
