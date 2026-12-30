package com.dewijones92.totum.playback.cast

import java.util.Locale
import kotlin.math.ceil

/** Totum's own live manifest as HLS playlists, for a device that does not read DASH. The pieces are the same ones. */
internal class LiveAsHls private constructor(
    private val pictures: List<Track>,
    private val sound: Track,
    private val publishedAtMs: Long,
) {
    internal data class Track(
        val index: Int,
        val codecs: String,
        val bandwidth: Int,
        val size: Pair<Int, Int>?,
        val first: Long,
        val pieceUs: Long,
        val address: String,
        val init: Pair<String, ByteSpan>?,
    )

    val hasPicture: Boolean get() = pictures.isNotEmpty()

    fun trackAt(index: Int): Track? = (pictures + sound).firstOrNull { it.index == index }

    fun master(withPicture: Boolean): String {
        val header = listOf("#EXTM3U", "#EXT-X-VERSION:7", "#EXT-X-INDEPENDENT-SEGMENTS")
        if (!withPicture || pictures.isEmpty()) {
            val about = "#EXT-X-STREAM-INF:BANDWIDTH=${sound.bandwidth},CODECS=\"${sound.codecs}\""
            return (header + about + playlistOf(sound) + "").joinToString("\n")
        }
        val group = "#EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID=\"sound\",NAME=\"Totum\",DEFAULT=YES,AUTOSELECT=YES," +
            "URI=\"${playlistOf(sound)}\""
        val variants = pictures.sortedByDescending { it.bandwidth }.flatMap { picture ->
            val size = picture.size?.let { (width, height) -> ",RESOLUTION=${width}x$height" }.orEmpty()
            listOf(
                "#EXT-X-STREAM-INF:BANDWIDTH=${picture.bandwidth + sound.bandwidth}," +
                    "CODECS=\"${picture.codecs},${sound.codecs}\"$size,AUDIO=\"sound\"",
                playlistOf(picture),
            )
        }
        return (header + group + variants + "").joinToString("\n")
    }

    /**
     * The window slides with the clock, and has no end as long as the stream is live. It stays [BEHIND] the clock,
     * because a device that asks for a piece before the source has it can stop, and nobody minds a few seconds.
     */
    fun media(index: Int, nowMs: Long): String? {
        val track = trackAt(index) ?: return null
        val sincePublished = ((nowMs - publishedAtMs) * MICROS_PER_MS / track.pieceUs).coerceAtLeast(0)
        val newest = track.first + READY_AT_FIRST - 1 - BEHIND + sincePublished
        val oldest = maxOf(track.first - BEHIND, newest - WINDOW + 1, 0L)
        val seconds = track.pieceUs / MICROS
        val lines = listOf(
            "#EXTM3U",
            "#EXT-X-VERSION:7",
            "#EXT-X-INDEPENDENT-SEGMENTS",
            "#EXT-X-TARGETDURATION:${ceil(seconds).toInt().coerceAtLeast(1)}",
            "#EXT-X-MEDIA-SEQUENCE:$oldest",
            "#EXT-X-MAP:URI=\"$index/$INIT\"",
        )
        val pieces = (oldest..newest).flatMap { number ->
            listOf("#EXTINF:${String.format(Locale.ROOT, "%.3f", seconds)},", "$index/$number$PIECE")
        }
        return (lines + pieces + "").joinToString("\n")
    }

    private fun playlistOf(track: Track) = "live/${track.index}.m3u8"

    companion object {
        const val ENTRY = "live.m3u8"
        const val INIT = "init.mp4"
        const val PIECE = ".m4s"

        private const val READY_AT_FIRST = 3
        private const val BEHIND = 1
        private const val WINDOW = 10
        private const val MICROS_PER_MS = 1000L
        private const val MICROS = 1_000_000.0
        private const val USUAL_SOUND_BANDWIDTH = 128_000

        private val SET = Regex("""<AdaptationSet\b[^>]*\bmimeType="([^"]+)"[^>]*>(.*?)</AdaptationSet>""", DOT)
        private val REPRESENTATION = Regex("""<Representation\b([^>]*)>(.*?)</Representation>""", DOT)
        private val TEMPLATE = Regex("""<SegmentTemplate\b([^>]*)>""")
        private val INITIAL = Regex("""<Initialization\b([^>]*)/>""")
        private val DOT get() = RegexOption.DOT_MATCHES_ALL

        /** Null when the manifest has no sound or picture that HLS carries. */
        fun of(manifest: String, publishedAtMs: Long): LiveAsHls? {
            var index = 0
            val tracks = SET.findAll(manifest).flatMap { set ->
                val mime = set.groupValues[1]
                REPRESENTATION.findAll(set.groupValues[2]).map { mime to trackOf(it, index++) }
            }.toList()
            val sound = tracks.firstOrNull { (mime, track) -> mime == "audio/mp4" && track.carries("mp4a") }?.second
            val pictures = tracks.filter { (mime, track) -> mime == "video/mp4" && track.carries("avc") }
            return sound?.let { LiveAsHls(pictures.mapNotNull { (_, track) -> track }, it, publishedAtMs) }
        }

        private fun Track?.carries(codec: String): Boolean = this != null && codecs.startsWith(codec)

        private fun trackOf(found: MatchResult, index: Int): Track? {
            val (about, inside) = found.destructured
            val template = TEMPLATE.find(inside)?.groupValues?.get(1) ?: return null
            val scale = template.value("timescale")?.toLongOrNull()?.takeIf { it > 0 } ?: return null
            val length = template.value("duration")?.toLongOrNull()?.takeIf { it > 0 } ?: return null
            val first = template.value("startNumber")?.toLongOrNull() ?: return null
            val address = template.value("media")?.substringBefore("\$Number\$") ?: return null
            val width = about.value("width")?.toIntOrNull()
            val height = about.value("height")?.toIntOrNull()
            return Track(
                index,
                about.value("codecs").orEmpty(),
                about.value("bandwidth")?.toIntOrNull()?.takeIf { it > 0 } ?: USUAL_SOUND_BANDWIDTH,
                if (width != null && height != null) width to height else null,
                first,
                length * MICROS.toLong() / scale,
                address,
                INITIAL.find(inside)?.groupValues?.get(1)?.let(::initOf),
            )
        }

        private fun initOf(about: String): Pair<String, ByteSpan>? {
            val address = about.value("sourceURL") ?: return null
            val range = about.value("range")?.split('-')?.mapNotNull(String::toLongOrNull).orEmpty()
            return if (range.size == 2) address to ByteSpan(range[0], range[1]) else null
        }

        private fun String.value(name: String): String? =
            Regex("""\b$name="([^"]*)"""").find(this)?.groupValues?.get(1)?.replace("&quot;", "\"")
                ?.replace("&lt;", "<")?.replace("&amp;", "&")
    }
}

/** What stands before the first moving part of a piece: how the picture or sound that follows is put together. */
internal object PieceHead {
    private const val HEADER = 8
    private const val NAME_AT = 4
    private const val BYTE = 0xFFL
    private const val BITS = 8

    fun of(piece: ByteArray): ByteArray? {
        var at = 0
        while (at + HEADER <= piece.size) {
            val size = (0 until NAME_AT).fold(0L) { sum, i -> (sum shl BITS) or (piece[at + i].toLong() and BYTE) }
            if (String(piece, at + NAME_AT, NAME_AT, Charsets.US_ASCII) == "moof") {
                return piece.copyOf(at).takeIf { at > 0 }
            }
            if (size < HEADER || at + size > piece.size) return null
            at += size.toInt()
        }
        return null
    }
}
