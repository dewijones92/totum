package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily

private const val HLS_MIME_TYPE = "application/vnd.apple.mpegurl"

public enum class CastFormat(
    public val file: String,
    public val mime: String,
    private val families: Set<VideoCodecFamily>?,
    private val containers: Set<Container>?,
    private val extraFileFamilies: Set<VideoCodecFamily> = emptySet(),
) {
    DASH("manifest.mpd", Http.MPD, families = null, containers = null),
    HLS(
        "hls.m3u8",
        HLS_MIME_TYPE,
        families = setOf(VideoCodecFamily.AVC, VideoCodecFamily.HEVC),
        containers = setOf(Container.MP4),
    ),
    HLS_FFMPEG(
        "hls.m3u8",
        HLS_MIME_TYPE,
        families = setOf(VideoCodecFamily.AVC, VideoCodecFamily.HEVC),
        containers = setOf(Container.MP4),
        extraFileFamilies = setOf(VideoCodecFamily.VP9, VideoCodecFamily.AV1),
    ),
    ;

    internal fun screenFor(screen: CastScreen?): CastScreen? = families?.let { carried ->
        (screen ?: CastScreen.of(null)).let { it.copy(codecs = it.codecs intersect carried) }
    } ?: screen

    /** What is only assumed of a screen keeps no picture from it, as long as a refusal still [hasAnotherWay]. */
    internal fun screenForFiles(screen: CastScreen?, hasAnotherWay: Boolean = false): CastScreen? = when {
        hasAnotherWay && families != null && screen?.known != true ->
            (screen ?: CastScreen.of(null))
                .copy(codecs = fileFamilies(), maxHeight = TALLEST, codecHeights = emptyMap())
        extraFileFamilies.isEmpty() || screen == null -> screenFor(screen)
        else -> screen.copy(codecs = screen.codecs intersect fileFamilies())
    }

    internal fun cutsFilesOf(family: VideoCodecFamily): Boolean =
        family == VideoCodecFamily.AVC || family == VideoCodecFamily.HEVC || family in extraFileFamilies

    private fun fileFamilies(): Set<VideoCodecFamily> = families.orEmpty() + extraFileFamilies

    internal fun carries(container: Container): Boolean = containers?.contains(container) ?: true

    public companion object {
        public const val HLS_MIME: String = HLS_MIME_TYPE
        public const val HLS_RELAY_MIME: String = Http.HLS_PLAYLIST

        public fun mimeOf(address: String, format: CastFormat): String =
            if (HlsRelay.serves(address)) HLS_RELAY_MIME else format.mime

        private const val TALLEST = 4320

        internal const val HLS_VIDEO: String = "hls-video.m3u8"
        internal const val HLS_SOUND: String = "hls-audio.m3u8"

        internal fun isManifest(what: String): Boolean =
            entries.any { it.file == what } || what == HLS_VIDEO || what == HLS_SOUND
    }
}
