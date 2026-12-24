package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.VideoProfile
import com.dewijones92.totum.domain.plainName

public enum class TrackKind { VIDEO, AUDIO }

public sealed interface PlaybackProblem {
    public val errorName: String

    public data class CannotDecode(
        public val track: TrackKind,
        public val format: String,
        override val errorName: String,
        public val formatSupported: Boolean = false,
        public val mimeType: String? = null,
        public val width: Int? = null,
        public val height: Int? = null,
        public val codecs: String? = null,
    ) : PlaybackProblem {
        public val decoderStopped: Boolean get() = formatSupported

        public val codecFamily: VideoCodecFamily? get() = VideoCodecFamily.ofMime(mimeType)
    }

    public data class Failed(override val errorName: String) : PlaybackProblem

    public data class NoTrackList(public val summary: String) : PlaybackProblem {
        override val errorName: String get() = "NO_TRACKS"
    }

    public data class NoDecoderForSound(public val format: String, public val instead: String?) : PlaybackProblem {
        override val errorName: String get() = "NO_SOUND_DECODER"
    }

    public val isPicture: Boolean get() = this is CannotDecode && track == TrackKind.VIDEO
}

public class ErroredFormat(
    public val mimeType: String?,
    public val codecs: String?,
    public val width: Int? = null,
    public val height: Int? = null,
    public val formatSupported: Boolean? = null,
) {
    public companion object {
        private val IN_MESSAGE = Regex("""Format\([^,]*, [^,]*, [^,]*, ([a-z]+/[^,\s]+), ([^,\s]*),""")
        private val SIZE_IN_MESSAGE = Regex("""\[(-?\d+), (-?\d+), """)
        private val SUPPORT_IN_MESSAGE = Regex("""format_supported=([A-Z_]+)""")

        public fun fromMessage(message: String?): ErroredFormat? {
            val found = message?.let(IN_MESSAGE::find) ?: return null
            val codecs = found.groupValues[2].takeIf { it != "null" && it.isNotBlank() }
            val size = SIZE_IN_MESSAGE.find(message, found.range.last)
            val support = SUPPORT_IN_MESSAGE.find(message)?.groupValues?.get(1)
            return ErroredFormat(
                mimeType = found.groupValues[1],
                codecs = codecs,
                width = size?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 },
                height = size?.groupValues?.get(2)?.toIntOrNull()?.takeIf { it > 0 },
                formatSupported = support?.let { it == "YES" },
            )
        }
    }
}

public fun problemOf(errorName: String, format: ErroredFormat?): PlaybackProblem {
    val mime = format?.mimeType
    val track = when {
        !errorName.startsWith(DECODER_ERRORS) || mime == null -> null
        mime.startsWith("video/") -> TrackKind.VIDEO
        mime.startsWith("audio/") -> TrackKind.AUDIO
        else -> null
    }
    return if (track == null) {
        PlaybackProblem.Failed(errorName)
    } else {
        PlaybackProblem.CannotDecode(
            track = track,
            format = CodecWords.of(mime, format?.codecs),
            errorName = errorName,
            formatSupported = format?.formatSupported == true,
            mimeType = mime,
            width = format?.width,
            height = format?.height,
            codecs = format?.codecs,
        )
    }
}

private const val DECODER_ERRORS = "ERROR_CODE_DECOD"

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
