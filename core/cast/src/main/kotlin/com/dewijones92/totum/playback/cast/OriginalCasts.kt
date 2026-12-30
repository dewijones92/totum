package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Fetched
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.playback.cast.control.DlnaFile
import com.dewijones92.totum.playback.cast.control.FileFacts
import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.NoOriginal
import com.dewijones92.totum.playback.cast.control.SubtitlesBeside
import com.dewijones92.totum.playback.cast.control.Takes
import com.dewijones92.totum.playback.cast.control.TakesFile
import com.dewijones92.totum.playback.cast.control.TakesFiles
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

public sealed interface Original {
    public class Given(
        public val url: String,
        public val type: String,
        public val file: FileFacts,
        public val subtitles: SubtitlesBeside? = null,
    ) : Original

    public class None(public val why: NoOriginal) : Original
}

internal sealed interface Look {
    val kind: FileKind?
    val cutUp: Takes

    class None(
        val why: NoOriginal,
        override val kind: FileKind? = null,
        override val cutUp: Takes = Takes.NOT_SAID,
    ) : Look

    data class Whole(
        val item: CastItem,
        val base: String,
        val address: String,
        val file: WholeFile,
        override val kind: FileKind,
        override val cutUp: Takes,
        val type: String,
        val unless: NoOriginal?,
        /** Null where the device cannot be told that there are any beside it. */
        val readsSubtitlesBeside: Takes? = null,
    ) : Look {
        /** The one that is switched on. A sound has none to show. */
        val subtitles: CastSubtitleSource? get() = item.subtitlesOn?.takeIf { kind.picture }

        val captions: CaptionsGo
            get() = when (readsSubtitlesBeside) {
                null -> CaptionsGo.Nowhere(Reason.THIS_WAY_CANNOT_CARRY_IT)
                Takes.NO -> CaptionsGo.Nowhere(Reason.CANNOT_PLAY_THIS_FORMAT)
                Takes.YES, Takes.NOT_SAID -> CaptionsGo.Beside
            }
    }
}

@Suppress("TooManyFunctions")
internal class OriginalCasts(
    private val upstream: (String, String?) -> UpstreamReply,
    private val lookMs: Long,
    private val later: (Long, () -> Unit) -> Unit,
    private val now: () -> Long,
    private val subtitlesFrom: (String, String?) -> UpstreamReply = upstream,
    private val fetched: (mediaId: String, soFar: Fetched) -> Unit,
) {
    private val entries = ConcurrentHashMap<String, Entry>()
    private val howMany = AtomicInteger()

    val inUse: Boolean get() = entries.isNotEmpty()

    fun look(item: CastItem, owner: String, base: String?, takes: TakesFiles, anyway: Boolean = false): Look {
        letGoOfWhat(owner)
        val address = item.wholeAddress()
        val takesNone = takes.takesNone?.takeUnless { anyway && it == NoOriginal.NO_SCREEN }
        return when {
            takesNone != null -> noneOf(item, takesNone)
            address == null -> noneOf(item, NoOriginal.COMES_APART)
            AddressSays.isAList(address) -> noneOf(item, NoOriginal.A_LIST)
            base == null -> noneOf(item, NoOriginal.NO_PLACE_TO_FETCH_IT)
            else -> readable(item, address) { file, kind, cutUp ->
                val taken = takes.takes(kind)
                val unless = (taken as? TakesFile.No)?.why
                if (unless != null && unless != NoOriginal.NOT_ON_ITS_LIST) {
                    noneOf(item, unless, kind, cutUp)
                } else {
                    val type = (taken as? TakesFile.As)?.type ?: kind.type
                    Look.Whole(item, base, address, file, kind, cutUp, type, unless, takes.readsSubtitlesBeside)
                }
            }
        }
    }

    fun give(look: Look.Whole, owner: String, token: String): Original.Given {
        val item = look.item
        val kind = look.kind
        val beside = look.subtitles?.takeIf { look.readsSubtitlesBeside != null }?.let { on ->
            SubtitlesBeside("${look.base}/c/$token/$SUBTITLES", SubtitleFiles.SUB_RIP, on.language)
        }
        entries[token] = Entry(look, owner, meterOf(item, token), beside, subtitlesFrom, howMany.incrementAndGet())
        val url = "${look.base}/c/$token/$NAME${endingOf(kind.type)}"
        Diag.log(
            "cast",
            "dewidebug ${item.mediaId} -> $url: the original, $kind, ${look.file.bytes} bytes, " +
                "${item.durationMs ?: "unknown"}ms, given to $owner as ${look.type}, " +
                "from ${if (look.address.startsWith("http")) "the web" else "disk"}" +
                look.unless?.let { ", although ${it.why}" }.orEmpty() +
                beside?.let { ", with its ${it.language ?: "und"} subtitles beside it" }.orEmpty(),
        )
        return Original.Given(url, look.type, FileFacts(kind, look.file.bytes, item.durationMs), beside)
    }

    private fun meterOf(item: CastItem, token: String) = FetchedMeter(later, now) { soFar ->
        if (entries.containsKey(token)) fetched(item.mediaId, soFar)
    }

    private fun readable(item: CastItem, address: String, use: (WholeFile, FileKind, Takes) -> Look): Look {
        val looked = awaiting("the look at the original of ${item.mediaId}", lookMs, letItFinish = true) {
            Looked(WholeFile.at(address, upstream))
        }
        val file = looked?.file
        if (looked == null || file == null) {
            return noneOf(item, if (looked == null) NoOriginal.NOT_READ_IN_TIME else NoOriginal.NOT_IN_PARTS)
        }
        val found = if (item.isStill) null else pictureIn(item, file)
        val kind = Stills.typeOf(address)?.let { FileKind(it) } ?: kindOf(address, file, found)
        return when {
            kind == null -> noneOf(item, NoOriginal.NOT_READ_IN_TIME)
            item.listening && kind.picture -> noneOf(item, NoOriginal.ONLY_THE_SOUND_OF_A_FILM)
            else -> use(file, kind, cutUp(found, address))
        }
    }

    private class Looked(val file: WholeFile?)

    private fun cutUp(found: FoundVideo?, address: String): Takes =
        if (found is FoundVideo.Unsendable && address.startsWith("http")) Takes.NO else Takes.NOT_SAID

    fun noneOf(
        item: CastItem,
        why: NoOriginal,
        kind: FileKind? = null,
        cutUp: Takes = Takes.NOT_SAID,
    ): Look.None {
        val what = kind?.let { " ($it)" }.orEmpty()
        Diag.log("cast", "dewidebug ${item.mediaId}: not given as its original$what: ${why.why}")
        return Look.None(why, kind, cutUp)
    }

    private fun letGoOfWhat(owner: String) {
        val before = entries.filterValues { it.owner == owner }.keys
        if (before.isNotEmpty()) later(STILL_ASKED_FOR_MS) { before.forEach(entries::remove) }
    }

    /**
     * The device has a whole file, so it hears of other subtitles only when that is sent again. What it had before
     * is kept for a while, and the map is in no order.
     */
    fun captionsOf(mediaId: String): CaptionsGiven? = entries.values
        .filter { it.mediaId == mediaId }
        .maxByOrNull { it.nth }
        ?.takeIf { it.canHaveSubtitles }
        ?.item?.let { CaptionsGiven(it.subtitles, it.defaultSubtitleLanguage) }

    fun askedFor(request: HttpRequest): Entry? = entries[tokenIn(request.path)]

    fun brokeOff(url: String): Boolean {
        val entry = entries.remove(tokenIn("/c/" + url.substringAfter("/c/", ""))) ?: return false
        Diag.warn("cast", "dewidebug ${entry.mediaId}: the original was not played [its source broke=${entry.broke}]")
        return entry.broke
    }

    fun release(mediaId: String) {
        entries.values.removeAll { it.mediaId == mediaId }
    }

    fun clear() = entries.clear()

    private fun pictureIn(item: CastItem, file: WholeFile): FoundVideo? =
        awaiting("the look for a picture in the original of ${item.mediaId}", lookMs, letItFinish = true) {
            try {
                VideoProbe.of(file::read, item.mediaId)
            } catch (e: UnreadableLayout) {
                FoundVideo.Unsendable("a film Totum cannot cut (${e.message})")
            }
        }

    private fun kindOf(address: String, file: WholeFile, found: FoundVideo?): FileKind? {
        val named = typeByName(address) ?: file.saidType?.takeIf { it.startsWith(VIDEO) || it.startsWith(AUDIO) }
        val picture = when (found) {
            null -> named?.startsWith(VIDEO) ?: return null
            is FoundVideo.NoPicture -> false
            else -> true
        }
        val type = typeOf(named ?: typeOfBytes(file), picture)
        val codecs = codecsOf(found)
        return FileKind(type, codecs?.substringBefore('.'), soundOf(found), DeepAvc.bitsOf(codecs))
    }

    private fun soundOf(found: FoundVideo?): String? = when (found) {
        is FoundVideo.Remuxed -> found.video.sound
        is FoundVideo.Fragmented -> found.sound
        is FoundVideo.Unsendable -> found.sound
        else -> null
    }

    private fun codecsOf(found: FoundVideo?): String? = when (found) {
        is FoundVideo.Remuxed -> found.video.codecs
        is FoundVideo.Fragmented -> found.layout.takeIf { it.isVideo }?.codecs
        else -> null
    }

    private fun typeOfBytes(file: WholeFile): String? {
        val head = file.read(ByteSpan(0, FIRST_FEW - 1))
        return when {
            Mp4Layout.isMp4(head) -> "video/mp4"
            Ebml.isEbml(head) -> "video/x-matroska"
            else -> null
        }
    }

    internal class Entry(
        look: Look.Whole,
        val owner: String,
        val meter: FetchedMeter,
        private val beside: SubtitlesBeside?,
        private val subtitlesFrom: (String, String?) -> UpstreamReply,
        val nth: Int,
    ) {
        val item = look.item
        private val kind = look.kind
        val picture = kind.picture
        val canHaveSubtitles = look.readsSubtitlesBeside != null && picture && item.subtitles.isNotEmpty()
        private val file = look.file
        private val type = look.type
        val mediaId: String get() = item.mediaId
        val address: String get() = item.wholeAddress().orEmpty()

        private val asked = AtomicInteger()

        @Volatile
        var broke = false
            private set

        /** Null when it is the film that is asked for. */
        fun subtitles(request: HttpRequest): HttpReply? {
            val on = item.subtitlesOn?.takeIf { request.path.substringBefore('?').endsWith("/$SUBTITLES") }
            return on?.let { SubtitleFiles.subRip(it, mediaId, subtitlesFrom) }
        }

        fun reply(request: HttpRequest): HttpReply {
            val range = request.header("range")
            val number = asked.incrementAndGet()
            if (number <= LOG_FIRST || number % LOG_EVERY == 0) {
                Diag.log(
                    "cast",
                    "dewidebug $mediaId: ${request.from} ${request.method} #$number of the original, range=$range",
                )
            }
            val part = LocalRanges.Part.of(range, file.bytes)
            val body = if (request.method == "HEAD") null else opened(part)
            val reply = LocalRanges.replyFor(file.bytes, range, type) { _, _ -> body ?: ByteArray(0).inputStream() }
            return reply.with(whatItSaysToDlna(request))
        }

        private fun opened(part: LocalRanges.Part): InputStream? = when (part) {
            LocalRanges.Part.None -> null
            LocalRanges.Part.Whole -> from(0, file.bytes)
            is LocalRanges.Part.Of -> from(part.first, part.length)
        }

        private fun from(first: Long, length: Long): InputStream =
            noted { Noted(file.from(first, length)) }.also { broke = false }

        private fun <T> noted(read: () -> T): T = try {
            read()
        } catch (e: IOException) {
            broke = true
            Diag.warn("cast", "dewidebug $mediaId: the source of the original broke: ${e.message}")
            throw e
        }

        private inner class Noted(source: InputStream) : FilterInputStream(source) {
            override fun read(): Int = noted { super.read() }
            override fun read(b: ByteArray, off: Int, len: Int): Int = noted { super.read(b, off, len) }
        }

        private fun whatItSaysToDlna(request: HttpRequest): Map<String, String> = buildMap {
            val mode = if (kind.still) "Interactive" else "Streaming"
            put("transferMode.dlna.org", request.header("transferMode.dlna.org") ?: mode)
            if (request.header("getcontentFeatures.dlna.org") == "1") {
                put("contentFeatures.dlna.org", DlnaFile.featuresOf(kind))
            }
            if (beside != null && request.header("getCaptionInfo.sec") == "1") put("CaptionInfo.sec", beside.url)
        }
    }

    private companion object {
        const val NAME = "original"
        const val SUBTITLES = "subtitles.srt"
        const val VIDEO = "video/"
        const val AUDIO = "audio/"
        const val STILL_ASKED_FOR_MS = 30_000L
        const val LOG_FIRST = 10
        const val LOG_EVERY = 50
        const val FIRST_FEW = 64L

        fun tokenIn(path: String): String {
            val parts = path.substringBefore('?').trim('/').split('/')
            return if (parts.first() == "c") parts.getOrNull(1).orEmpty() else ""
        }

        fun typeByName(address: String): String? {
            val said = Regex("[?&]mime=([^&]+)").find(address)?.takeIf { isYouTubes(address) }?.groupValues?.get(1)
            if (said != null) return URLDecoder.decode(said, Charsets.UTF_8.name())
            val name = address.substringBefore('?').substringBefore('#').substringAfterLast('/')
            return SharedFiles.typeOf(File(name), Sharing.MEDIA)?.takeUnless { it.startsWith("image/") }
        }

        fun typeOf(named: String?, picture: Boolean): String = when {
            named == null -> if (picture) "video/mp4" else "audio/mpeg"
            else -> (if (picture) VIDEO else AUDIO) + named.substringAfter('/')
        }

        fun endingOf(type: String): String = "." + (SharedFiles.endingOf(type) ?: type.substringAfter('/'))
    }
}

private fun HttpReply.with(more: Map<String, String>): HttpReply = when (this) {
    is HttpReply.Bytes -> copy(extra = extra + more)
    is HttpReply.Stream -> HttpReply.Stream(status, type, length, extra + more, open)
}

/** Null where picture and sound lie apart. */
internal fun CastItem.wholeAddress(): String? = when {
    listening -> separateAudioUrl ?: uri
    separateAudioUrl == null -> uri
    else -> null
}
