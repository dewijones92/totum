package com.dewijones92.totum.video

import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaCodecList
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.VideoProfile
import com.dewijones92.totum.domain.videoLevelOf
import android.media.MediaFormat as AndroidMediaFormat

/**
 * [VideoCodecSupport] backed by the platform's decoder list. Answers per codec and
 * per size, because plenty of devices decode a codec at 1080p but not at 2160p.
 *
 * Unknown codecs are allowed through: refusing what we can't identify would hide
 * playable streams, and playback failure is recoverable while a missing quality is
 * invisible.
 */
public class PlatformVideoCodecSupport : VideoCodecSupport {

    private val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS)

    override fun canDecode(codec: String?, width: Int?, height: Int?): Boolean {
        if (codec.toMimeType() == null) return true
        // findDecoderForFormat honours the size keys, so this answers "at this
        // resolution" rather than merely "this codec exists".
        val decodable = runCatching { decoderName(codec, width, height) != null }.getOrDefault(true)
        // Only rejections are logged: they are rare, and they are exactly what you
        // want to see when a quality you expected isn't on offer.
        if (!decodable) {
            Diag.log(
                "codec",
                "no decoder for $codec at ${width}x$height — quality withheld " +
                    "[profile=${VideoProfile.of(codec) ?: "everyday"} level=${videoLevelOf(codec) ?: "?"}]",
            )
        }
        return decodable
    }

    override fun isHardware(codec: String?, width: Int?, height: Int?): Boolean {
        val name = runCatching { decoderName(codec, width, height) }.getOrNull() ?: return false
        return runCatching {
            decoders.codecInfos.firstOrNull { it.name == name }?.isHardwareAccelerated == true
        }.getOrDefault(false)
    }

    private fun decoderName(codec: String?, width: Int?, height: Int?): String? {
        val mime = codec.toMimeType() ?: return null
        val profiles = VideoProfile.of(codec)?.platformProfiles().orEmpty()
        val asked = if (profiles.isEmpty() || !profilesAreDeclared(mime)) listOf(null) else profiles
        return asked.firstNotNullOfOrNull { profile ->
            decoders.findDecoderForFormat(formatOf(mime, width, height, profile))
        }
    }

    private fun formatOf(mime: String, width: Int?, height: Int?, profile: Int?) = AndroidMediaFormat().apply {
        setString(AndroidMediaFormat.KEY_MIME, mime)
        if (width != null && height != null) {
            setInteger(AndroidMediaFormat.KEY_WIDTH, width)
            setInteger(AndroidMediaFormat.KEY_HEIGHT, height)
        }
        profile?.let { setInteger(AndroidMediaFormat.KEY_PROFILE, it) }
    }

    private fun profilesAreDeclared(mime: String): Boolean = decoders.codecInfos
        .filter { info -> !info.isEncoder && info.supportedTypes.any { it.equals(mime, ignoreCase = true) } }
        .all { it.getCapabilitiesForType(mime).profileLevels.isNotEmpty() }

    /** yt-dlp's codec string → the Android MIME type; null when unrecognised. */
    fun snapshot(): List<PhoneDecoder> = PhoneCodecs.FAMILIES.mapNotNull { family ->
        val codec = family.name.lowercase()
        val probe = PROBE_CODECS.getValue(family)
        val height = PROBE_HEIGHTS.firstOrNull { canDecode(probe, it * WIDE / TALL, it) } ?: return@mapNotNull null
        PhoneDecoder(codec, height, isHardware(probe, height * WIDE / TALL, height))
    }.also { Diag.log("codec", "decoders told to home: ${it.joinToString(transform = ::describeDecoder)}") }

    private fun describeDecoder(decoder: PhoneDecoder): String =
        "${decoder.codec}≤${decoder.maxHeight}p ${if (decoder.hardware) "hardware" else "software"}"

    private fun String?.toMimeType(): String? = when (VideoCodecFamily.of(this)) {
        VideoCodecFamily.AVC -> AndroidMediaFormat.MIMETYPE_VIDEO_AVC
        VideoCodecFamily.HEVC -> AndroidMediaFormat.MIMETYPE_VIDEO_HEVC
        VideoCodecFamily.VP9 -> AndroidMediaFormat.MIMETYPE_VIDEO_VP9
        VideoCodecFamily.VP8 -> AndroidMediaFormat.MIMETYPE_VIDEO_VP8
        VideoCodecFamily.AV1 -> AndroidMediaFormat.MIMETYPE_VIDEO_AV1
        null -> null
    }
}

private fun VideoProfile.platformProfiles(): List<Int> = when (this) {
    VideoProfile.AVC_HIGH_10 -> listOf(CodecProfileLevel.AVCProfileHigh10)
    VideoProfile.AVC_HIGH_422 -> listOf(CodecProfileLevel.AVCProfileHigh422)
    VideoProfile.AVC_HIGH_444 -> listOf(CodecProfileLevel.AVCProfileHigh444)
    VideoProfile.HEVC_MAIN_10 -> listOf(
        CodecProfileLevel.HEVCProfileMain10,
        CodecProfileLevel.HEVCProfileMain10HDR10,
        CodecProfileLevel.HEVCProfileMain10HDR10Plus,
    )
    VideoProfile.VP9_10_BIT -> listOf(
        CodecProfileLevel.VP9Profile2,
        CodecProfileLevel.VP9Profile2HDR,
        CodecProfileLevel.VP9Profile2HDR10Plus,
    )
    VideoProfile.AV1_10_BIT -> listOf(
        CodecProfileLevel.AV1ProfileMain10,
        CodecProfileLevel.AV1ProfileMain10HDR10,
        CodecProfileLevel.AV1ProfileMain10HDR10Plus,
    )
    VideoProfile.HEVC_RANGE_EXTENSIONS, VideoProfile.VP9_12_BIT, VideoProfile.AV1_12_BIT -> emptyList()
}

fun decodesTenBitHevc(): Boolean = runCatching {
    MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos
        .filter { !it.isEncoder && AndroidMediaFormat.MIMETYPE_VIDEO_HEVC in it.supportedTypes }
        .any { info ->
            info.getCapabilitiesForType(AndroidMediaFormat.MIMETYPE_VIDEO_HEVC).profileLevels
                .any { it.profile == CodecProfileLevel.HEVCProfileMain10 }
        }
}.getOrDefault(false).also { Diag.log("codec", "10-bit HEVC decoder on this phone: $it") }

private val PROBE_HEIGHTS = listOf(2160, 1440, 1080, 720, 480)
private const val WIDE = 16
private const val TALL = 9
private val PROBE_CODECS = mapOf(
    VideoCodecFamily.AVC to "avc1",
    VideoCodecFamily.HEVC to "hev1",
    VideoCodecFamily.VP9 to "vp09",
    VideoCodecFamily.AV1 to "av01",
)
