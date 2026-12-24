package com.dewijones92.totum.domain

import java.util.Locale

public enum class VideoProfile(public val family: VideoCodecFamily, public val words: String) {
    AVC_HIGH_10(VideoCodecFamily.AVC, "10-bit"),
    AVC_HIGH_422(VideoCodecFamily.AVC, "4:2:2"),
    AVC_HIGH_444(VideoCodecFamily.AVC, "4:4:4"),
    HEVC_MAIN_10(VideoCodecFamily.HEVC, "10-bit"),
    HEVC_RANGE_EXTENSIONS(VideoCodecFamily.HEVC, "(profile 4)"),
    VP9_10_BIT(VideoCodecFamily.VP9, "10-bit"),
    VP9_12_BIT(VideoCodecFamily.VP9, "12-bit"),
    AV1_10_BIT(VideoCodecFamily.AV1, "10-bit"),
    AV1_12_BIT(VideoCodecFamily.AV1, "12-bit"),
    ;

    public companion object {
        private const val PROFILE_PART = 1
        private const val DEPTH_PART = 3
        private const val HEX = 16
        private const val HIGH_10 = 0x6E
        private const val HIGH_422 = 0x7A
        private const val HIGH_444 = 0xF4
        private const val MAIN_10 = 2
        private const val RANGE_EXTENSIONS = 4
        private const val VP9_DEEP_PROFILE = 2
        private const val TEN_BIT = 10
        private const val TWELVE_BIT = 12

        public fun of(codec: String?): VideoProfile? {
            val parts = codec?.trim()?.split('.') ?: return null
            val profile = parts.getOrNull(PROFILE_PART)
            val depth = parts.getOrNull(DEPTH_PART)?.toIntOrNull()
            return when (VideoCodecFamily.of(codec)) {
                VideoCodecFamily.AVC -> avc(profile)
                VideoCodecFamily.HEVC -> hevc(profile)
                VideoCodecFamily.VP9 -> vp9(profile, depth)
                VideoCodecFamily.AV1 -> byDepth(depth, AV1_10_BIT, AV1_12_BIT)
                VideoCodecFamily.VP8, null -> null
            }
        }

        private fun avc(profile: String?): VideoProfile? = when (profile?.take(2)?.toIntOrNull(HEX)) {
            HIGH_10 -> AVC_HIGH_10
            HIGH_422 -> AVC_HIGH_422
            HIGH_444 -> AVC_HIGH_444
            else -> null
        }

        private fun hevc(profile: String?): VideoProfile? =
            when (profile?.uppercase(Locale.ROOT)?.trimStart('A', 'B', 'C')?.toIntOrNull()) {
                MAIN_10 -> HEVC_MAIN_10
                RANGE_EXTENSIONS -> HEVC_RANGE_EXTENSIONS
                else -> null
            }

        private fun vp9(profile: String?, depth: Int?): VideoProfile? =
            byDepth(depth ?: TEN_BIT.takeIf { profile?.toIntOrNull() == VP9_DEEP_PROFILE }, VP9_10_BIT, VP9_12_BIT)

        private fun byDepth(depth: Int?, ten: VideoProfile, twelve: VideoProfile): VideoProfile? = when (depth) {
            TEN_BIT -> ten
            TWELVE_BIT -> twelve
            else -> null
        }
    }
}

private const val LEVEL_PART = 2
private const val HEVC_LEVEL_PART = 3
private const val HEVC_LEVEL_UNIT = 30.0
private const val LEVEL_UNIT = 10.0
private const val AVC_LEVEL_AT = 4
private const val AVC_CODE_LENGTH = 6
private const val HEX_RADIX = 16
private const val AV1_FIRST_LEVEL = 2
private const val AV1_STEPS = 4

public fun videoLevelOf(codec: String?): String? {
    val parts = codec?.trim()?.split('.') ?: return null
    val level = when (VideoCodecFamily.of(codec)) {
        VideoCodecFamily.AVC -> parts.getOrNull(1)?.takeIf { it.length == AVC_CODE_LENGTH }
            ?.drop(AVC_LEVEL_AT)?.toIntOrNull(HEX_RADIX)?.let { it / LEVEL_UNIT }
        VideoCodecFamily.HEVC -> parts.getOrNull(HEVC_LEVEL_PART)?.drop(1)?.toIntOrNull()?.let { it / HEVC_LEVEL_UNIT }
        VideoCodecFamily.VP9 -> parts.getOrNull(LEVEL_PART)?.toIntOrNull()?.let { it / LEVEL_UNIT }
        VideoCodecFamily.AV1 -> parts.getOrNull(LEVEL_PART)?.dropLast(1)?.toIntOrNull()
            ?.let { AV1_FIRST_LEVEL + it / AV1_STEPS + (it % AV1_STEPS) / LEVEL_UNIT }
        VideoCodecFamily.VP8, null -> null
    }
    return level?.takeIf { it > 0 }?.let { "%.1f".format(Locale.ROOT, it) }
}

public fun videoWordsOf(codec: String?): String? {
    val family = VideoCodecFamily.of(codec) ?: return null
    return listOfNotNull(family.plainName, VideoProfile.of(codec)?.words).joinToString(" ")
}
