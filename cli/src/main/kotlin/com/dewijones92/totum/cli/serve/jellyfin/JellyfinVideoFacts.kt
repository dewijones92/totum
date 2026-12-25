package com.dewijones92.totum.cli.serve.jellyfin

import com.dewijones92.totum.data.jellyfin.JellyfinVideo
import com.dewijones92.totum.domain.VideoCodecFamily
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.util.Locale

internal fun videoOf(item: JsonObject): JellyfinVideo? {
    val source = (item["MediaSources"] as? JsonArray)?.firstOrNull() as? JsonObject
    return (source?.get("MediaStreams") as? JsonArray).orEmpty()
        .mapNotNull { it as? JsonObject }
        .filter { it.words("Type") == "Video" }
        .firstNotNullOfOrNull(::videoFactsOf)
}

private fun videoFactsOf(stream: JsonObject): JellyfinVideo? {
    val family = VideoCodecFamily.of(stream.words("Codec")) ?: return null
    val width = stream.count("Width") ?: return null
    val height = stream.count("Height") ?: return null
    val profile = stream.words("Profile").orEmpty()
    val level = stream.count("Level") ?: 0
    val depth = stream.count("BitDepth") ?: if (profile.endsWith(" 10")) TEN_BIT else EIGHT_BIT
    return JellyfinVideo(codecStringOf(family, profile, level, depth), width, height)
}

private fun codecStringOf(family: VideoCodecFamily, profile: String, level: Int, depth: Int): String = when (family) {
    VideoCodecFamily.AVC -> "avc1.%02X00%02X".format(Locale.ROOT, avcProfile(profile, depth), level)
    VideoCodecFamily.HEVC -> when {
        depth > TEN_BIT || profile.startsWith("Rext", ignoreCase = true) -> "hvc1.4.10.L$level"
        depth == TEN_BIT -> "hvc1.2.4.L$level"
        else -> "hvc1.1.6.L$level"
    }
    VideoCodecFamily.VP9 ->
        "vp09.%02d.%02d.%02d".format(Locale.ROOT, if (depth > EIGHT_BIT) VP9_DEEP else 0, level, depth)
    VideoCodecFamily.AV1 -> "av01.0.%02dM.%02d".format(Locale.ROOT, level, depth)
    VideoCodecFamily.VP8 -> "vp8"
}

private fun avcProfile(profile: String, depth: Int): Int = when {
    "4:4:4" in profile -> AVC_HIGH_444
    "4:2:2" in profile -> AVC_HIGH_422
    depth >= TEN_BIT -> AVC_HIGH_10
    else -> AVC_HIGH
}

private fun JsonObject.words(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.count(key: String): Int? =
    words(key)?.toDoubleOrNull()?.toInt()?.takeIf { it > 0 }

private const val EIGHT_BIT = 8
private const val TEN_BIT = 10
private const val VP9_DEEP = 2
private const val AVC_HIGH = 0x64
private const val AVC_HIGH_10 = 0x6E
private const val AVC_HIGH_422 = 0x7A
private const val AVC_HIGH_444 = 0xF4
