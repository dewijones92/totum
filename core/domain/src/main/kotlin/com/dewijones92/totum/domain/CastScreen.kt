package com.dewijones92.totum.domain

public enum class VideoCodecFamily(public val prefixes: List<String>) {
    AVC(listOf("avc", "h264")),
    HEVC(listOf("hev", "hvc", "h265")),
    VP9(listOf("vp9", "vp09")),
    VP8(listOf("vp8", "vp08")),
    AV1(listOf("av01", "av1")),
    ;

    public companion object {
        public fun of(codec: String?): VideoCodecFamily? {
            val c = codec?.lowercase()?.trim() ?: return null
            return entries.firstOrNull { family -> family.prefixes.any(c::startsWith) }
        }

        public fun ofMime(mimeType: String?): VideoCodecFamily? = when (mimeType?.lowercase()) {
            "video/avc" -> AVC
            "video/hevc", "video/dolby-vision" -> HEVC
            "video/x-vnd.on2.vp9" -> VP9
            "video/x-vnd.on2.vp8" -> VP8
            "video/av01" -> AV1
            else -> null
        }
    }
}

public val VideoCodecFamily.mimeType: String
    get() = when (this) {
        VideoCodecFamily.AVC -> "video/avc"
        VideoCodecFamily.HEVC -> "video/hevc"
        VideoCodecFamily.VP9 -> "video/x-vnd.on2.vp9"
        VideoCodecFamily.VP8 -> "video/x-vnd.on2.vp8"
        VideoCodecFamily.AV1 -> "video/av01"
    }

public val VideoCodecFamily.plainName: String
    get() = when (this) {
        VideoCodecFamily.AVC -> "H.264"
        VideoCodecFamily.HEVC -> "HEVC"
        VideoCodecFamily.VP9 -> "VP9"
        VideoCodecFamily.VP8 -> "VP8"
        VideoCodecFamily.AV1 -> "AV1"
    }

public data class CastScreen(
    val model: String,
    val codecs: Set<VideoCodecFamily>,
    val maxHeight: Int,
    val known: Boolean,
    val codecHeights: Map<VideoCodecFamily, Int> = emptyMap(),
    val order: List<VideoCodecFamily> = PREFERRED,
    val switchesPicture: Boolean = false,
) {
    public fun maxHeightOf(family: VideoCodecFamily): Int = minOf(maxHeight, codecHeights[family] ?: maxHeight)

    public fun canDecode(codec: String?, height: Int?): Boolean {
        val family = VideoCodecFamily.of(codec)?.takeIf { it in PREFERRED } ?: return true
        return family in codecs && (height == null || height <= maxHeightOf(family))
    }

    public fun preference(codec: String?): Int =
        VideoCodecFamily.of(codec)?.let { order.indexOf(it) }?.takeIf { it >= 0 } ?: Int.MAX_VALUE

    public fun without(refused: Set<VideoCodecFamily>): CastScreen {
        val left = codecs - refused
        return if (left.isEmpty() || left == codecs) this else copy(codecs = left)
    }

    public fun bestOf(offered: List<Pair<String?, Int>>): Int =
        offered.filter { (codec, height) -> canDecode(codec, height) }.maxOfOrNull { it.second } ?: maxHeight

    public val label: String
        get() = "$model (${heights { it.name }}${if (known) "" else ", assumed"})"

    public val whatItShows: String?
        get() = if (known) heights { it.plainName } else null

    private fun heights(nameOf: (VideoCodecFamily) -> String): String =
        codecs.sortedBy { PREFERRED.indexOf(it) }.groupBy(::maxHeightOf).entries
            .sortedByDescending { it.key }
            .joinToString(", ") { (height, families) ->
                "${families.joinToString("/", transform = nameOf)} up to ${height}p"
            }

    public companion object {
        private const val UHD = 2160
        private const val FULL_HD = 1080
        private const val UNKNOWN = "unknown Cast device"
        private val PREFERRED = listOf(
            VideoCodecFamily.AV1,
            VideoCodecFamily.VP9,
            VideoCodecFamily.HEVC,
            VideoCodecFamily.AVC,
        )
        private val SAFEST_FIRST = listOf(
            VideoCodecFamily.AVC,
            VideoCodecFamily.HEVC,
            VideoCodecFamily.VP9,
            VideoCodecFamily.AV1,
        )
        private val PLAIN = setOf(VideoCodecFamily.VP9, VideoCodecFamily.AVC)
        private val MEASURED = PLAIN + VideoCodecFamily.HEVC
        private val LG_2020_ON = Regex("""^(OLED|QNED|NANO)\d{2}[A-Z]\d""", RegexOption.IGNORE_CASE)

        public fun rank(codec: String?): Int =
            VideoCodecFamily.of(codec)?.let { PREFERRED.indexOf(it) }?.takeIf { it >= 0 } ?: Int.MAX_VALUE

        public fun of(modelName: String?): CastScreen {
            val model = modelName?.trim().orEmpty()
            val lower = model.lowercase()
            return when {
                lower.contains("chromecast ultra") -> CastScreen(model, MEASURED, FULL_HD, known = true)
                lower.contains("webos") || LG_2020_ON.containsMatchIn(model) -> CastScreen(
                    model,
                    MEASURED,
                    UHD,
                    known = true,
                    codecHeights = mapOf(VideoCodecFamily.AVC to FULL_HD),
                )
                else -> CastScreen(model.ifEmpty { UNKNOWN }, PLAIN, FULL_HD, known = false, order = SAFEST_FIRST)
            }
        }
    }
}
