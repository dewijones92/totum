package com.dewijones92.totum.playback.cast

import java.util.Locale
import kotlin.math.ceil

internal class HlsSegment(val url: String, val seconds: Double, val bytes: ByteSpan? = null)

internal class HlsPicture(
    val codecs: String,
    val width: Int,
    val height: Int,
    val bandwidth: Int,
    val playlist: String,
)

internal object HlsPlaylist {

    fun sound(
        durationMs: Long,
        segmentSamples: Long,
        sampleRate: Int,
        initUrl: String,
        segmentUrl: (Int) -> String,
    ): String? {
        if (durationMs <= 0 || segmentSamples <= 0 || sampleRate <= 0) return null
        val segmentMs = segmentSamples * MS / sampleRate
        val count = ceil(durationMs.toDouble() / segmentMs).toInt()
        val segments = List(count) { n ->
            val ms = if (n == count - 1) durationMs - n * segmentMs else segmentMs
            HlsSegment(segmentUrl(n), ms / MS_D)
        }
        return media(initUrl, null, segments, ceil(segmentMs / MS_D).toInt())
    }

    fun media(initUrl: String, initBytes: ByteSpan?, segments: List<HlsSegment>, targetSeconds: Int? = null): String {
        val longest = targetSeconds ?: ceil(segments.maxOfOrNull { it.seconds } ?: 1.0).toInt()
        val text = StringBuilder()
        text.append("#EXTM3U\n#EXT-X-VERSION:7\n#EXT-X-PLAYLIST-TYPE:VOD\n#EXT-X-INDEPENDENT-SEGMENTS\n")
        text.append("#EXT-X-TARGETDURATION:$longest\n#EXT-X-MEDIA-SEQUENCE:0\n")
        text.append("#EXT-X-MAP:URI=\"$initUrl\"${initBytes?.let { ",BYTERANGE=\"${range(it)}\"" }.orEmpty()}\n")
        segments.forEach { segment ->
            text.append("#EXTINF:${String.format(Locale.ROOT, "%.3f", segment.seconds)},\n")
            segment.bytes?.let { text.append("#EXT-X-BYTERANGE:${range(it)}\n") }
            text.append("${segment.url}\n")
        }
        text.append("#EXT-X-ENDLIST\n")
        return text.toString()
    }

    fun subtitleMedia(segmentUrl: String, durationMs: Long?): String {
        val seconds = (durationMs?.takeIf { it > 0 } ?: UNKNOWN_SUBTITLE_LENGTH_MS) / MS_D
        return listOf(
            "#EXTM3U",
            "#EXT-X-VERSION:3",
            "#EXT-X-TARGETDURATION:${ceil(seconds).toInt().coerceAtLeast(1)}",
            "#EXT-X-MEDIA-SEQUENCE:0",
            "#EXT-X-PLAYLIST-TYPE:VOD",
            "#EXTINF:${String.format(Locale.ROOT, "%.3f", seconds)},",
            segmentUrl,
            "#EXT-X-ENDLIST",
            "",
        ).joinToString("\n")
    }

    fun defaultSubtitleIndex(subtitles: List<CastSubtitleSource>, preferredLanguage: String?): Int? {
        val offered = subtitles.map { CaptionPick.normal(it.language.orEmpty()) }
        if (preferredLanguage == CaptionPick.NOT_SAID) return offered.indexOf("").takeIf { it >= 0 }
        val wanted = preferredLanguage?.let(CaptionPick::normal)?.takeIf { it.isNotEmpty() } ?: return null
        return CaptionPick.indexOf(offered, listOf(wanted))
    }

    fun subtitleLines(
        subtitles: List<CastSubtitleSource>,
        groupId: String = SUBTITLE_GROUP,
        defaultIndex: Int? = null,
    ): List<String> {
        val names = mutableSetOf<String>()
        return subtitles.mapIndexed { i, sub ->
            val language = sub.language?.trim()?.replace('"', '\'')?.ifBlank { null } ?: "und"
            val base = (sub.label ?: sub.language ?: "Subtitles").replace('"', '\'')
            val name = if (names.add(base)) base else "$base ($i)".also(names::add)
            val chosen = if (defaultIndex == i) "YES" else "NO"
            "#EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID=\"$groupId\",NAME=\"$name\",LANGUAGE=\"$language\"," +
                "DEFAULT=$chosen,AUTOSELECT=$chosen,URI=\"subtitles/$i.m3u8\""
        }
    }

    fun master(
        picture: HlsPicture,
        sound: CastAudio.Processed,
        videoUrl: String,
        soundUrl: String,
        subtitles: List<CastSubtitleSource> = emptyList(),
        defaultSubtitleIndex: Int? = null,
    ): String {
        val subLines = subtitleLines(subtitles, SUBTITLE_GROUP, defaultSubtitleIndex)
        val subAttr = if (subLines.isNotEmpty()) ",SUBTITLES=\"$SUBTITLE_GROUP\"" else ""
        return (
            listOf(
                "#EXTM3U",
                "#EXT-X-VERSION:7",
                "#EXT-X-INDEPENDENT-SEGMENTS",
                "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"$SOUND_GROUP\",NAME=\"Totum\",DEFAULT=YES,AUTOSELECT=YES," +
                    "CHANNELS=\"${sound.channels}\",URI=\"$soundUrl\"",
            ) + subLines + listOf(
                "#EXT-X-STREAM-INF:BANDWIDTH=${picture.bandwidth + DashManifest.AUDIO_BANDWIDTH}," +
                    "CODECS=\"${picture.codecs},${sound.codecs}\",RESOLUTION=${picture.width}x${picture.height}," +
                    "AUDIO=\"$SOUND_GROUP\"$subAttr",
                videoUrl,
                "",
            )
            ).joinToString("\n")
    }

    private fun range(span: ByteSpan): String = "${span.last - span.first + 1}@${span.first}"

    private const val MS = 1000L
    private const val MS_D = 1000.0
    private const val SOUND_GROUP = "sound"
    internal const val SUBTITLE_GROUP = "subs"
    internal const val UNKNOWN_SUBTITLE_LENGTH_MS = 43_200_000L
}
