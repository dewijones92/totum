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
    internal val pictureEnding: String = "",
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
    HLS_KODI_DLNA(
        "hls.m3u8",
        HLS_MIME_TYPE,
        families = setOf(VideoCodecFamily.AVC, VideoCodecFamily.HEVC),
        containers = setOf(Container.MP4),
        extraFileFamilies = setOf(VideoCodecFamily.VP9, VideoCodecFamily.AV1),
        pictureEnding = ".mp4",
    ),
    ;

    public val onTheWire: String get() = if (this == HLS_KODI_DLNA) HLS_FFMPEG.name else name

    internal fun screenFor(screen: CastScreen?): CastScreen? = families?.let { carried ->
        (screen ?: CastScreen.of(null)).let { it.copy(codecs = it.codecs intersect carried) }
    } ?: screen

    internal fun screenForFiles(screen: CastScreen?): CastScreen? =
        if (extraFileFamilies.isEmpty() || screen == null) {
            screenFor(screen)
        } else {
            screen.copy(codecs = screen.codecs intersect fileFamilies())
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

        internal const val HLS_VIDEO: String = "hls-video.m3u8"
        internal const val HLS_SOUND: String = "hls-audio.m3u8"

        private val NAMED_PICTURE = Regex("""(video(?:/r\d+)?)\.mp4""")

        internal fun withoutPictureEnding(what: String): String =
            NAMED_PICTURE.matchEntire(what)?.groupValues?.get(1) ?: what

        internal fun isManifest(what: String): Boolean =
            entries.any { it.file == what } || what == HLS_VIDEO || what == HLS_SOUND
    }
}
