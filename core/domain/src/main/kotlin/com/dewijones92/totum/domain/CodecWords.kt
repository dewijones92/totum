package com.dewijones92.totum.domain

public object CodecWords {
    private val NAMES = mapOf(
        "video/x-vnd.on2.vp8" to "VP8",
        "video/dolby-vision" to "Dolby Vision",
        "video/mp4v-es" to "MPEG-4",
        "video/mpeg2" to "MPEG-2",
        "audio/ac3" to "AC-3",
        "audio/eac3" to "E-AC-3",
        "audio/eac3-joc" to "E-AC-3",
        "audio/vnd.dts" to "DTS",
        "audio/vnd.dts.hd" to "DTS",
        "audio/true-hd" to "TrueHD",
        "audio/mp4a-latm" to "AAC",
        "audio/opus" to "Opus",
        "audio/vorbis" to "Vorbis",
        "audio/flac" to "FLAC",
        "audio/mpeg" to "MP3",
        "audio/mpeg-L2" to "MP2",
        "audio/ac4" to "AC-4",
        "audio/x-unknown" to "an unknown format",
    )

    public fun of(mimeType: String?, codecs: String?): String {
        if (mimeType == null) return codecs ?: "an unknown format"
        val family = VideoCodecFamily.ofMime(mimeType).takeUnless { mimeType in NAMES }
        val special = VideoProfile.of(codecs)?.takeIf { it.family == family }?.words
        return family?.let { listOfNotNull(it.plainName, special).joinToString(" ") }
            ?: NAMES[mimeType]
            ?: codecs
            ?: mimeType.substringAfter('/').uppercase()
    }
}
