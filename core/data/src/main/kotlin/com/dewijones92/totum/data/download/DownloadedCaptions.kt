package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.PoliteGate
import com.dewijones92.totum.common.SubtitleFormat
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.captions.CaptionKeepPlan
import com.dewijones92.totum.data.captions.CaptionOffer
import com.dewijones92.totum.data.captions.CaptionWish
import com.dewijones92.totum.data.captions.KeepPick
import com.dewijones92.totum.data.captions.OfferedFormat
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.transcript.TranscriptFormat
import com.dewijones92.totum.data.transcript.TranscriptParser
import com.dewijones92.totum.data.transcript.toWebVtt
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

public data class CaptionOffered(val tracks: List<CaptionOffer>, val note: String)

public fun interface CaptionOffers {
    public suspend fun offered(item: PlayableItem, audioOnly: Boolean): CaptionOffered
}

public interface CaptionKeeper {
    public suspend fun keep(item: PlayableItem, audioOnly: Boolean)

    public fun forget(id: MediaItemId)

    public companion object {
        public val NONE: CaptionKeeper = object : CaptionKeeper {
            override suspend fun keep(item: PlayableItem, audioOnly: Boolean): Unit = Unit

            override fun forget(id: MediaItemId): Unit = Unit
        }
    }
}

public class DownloadedCaptions(
    private val downloadDir: File,
    private val offers: CaptionOffers,
    private val fetcher: HttpTextFetcher,
    private val wish: () -> CaptionWish,
    private val parsing: CoroutineDispatcher = Dispatchers.Default,
) : CaptionKeeper {

    override suspend fun keep(item: PlayableItem, audioOnly: Boolean) {
        val id = item.item.id
        val wanted = wish()
        withContext(PoliteGate.background()) {
            val offered = offers.offered(item, audioOnly)
            val plan = CaptionKeepPlan.choose(offered.tracks, wanted)
            Diag.log(
                TAG,
                "dewidebug ${id.value} choosing the caption file(s) to keep with its download " +
                    "[audioOnly=$audioOnly wanted=${wanted.language} second=${wanted.second ?: "off"} " +
                    "offered=${offered.tracks.joinToString { it.describes }.ifEmpty { "none" }} " +
                    "why-none-offered=${offered.note}]: ${plan.summary}",
            )
            if (plan.picks.isEmpty()) {
                Vitals.add("captions.noneKept")
                return@withContext
            }
            save(id, plan.picks)
        }
    }

    public fun tracksFor(id: MediaItemId): List<SubtitleTrack> {
        val dir = dirOf(id)
        val index = File(dir, INDEX)
        if (!index.isFile) return emptyList()
        return runCatching { index.readLines() }.getOrDefault(emptyList()).mapNotNull { line -> trackOf(dir, line) }
    }

    override fun forget(id: MediaItemId) {
        val dir = dirOf(id)
        if (!dir.exists()) return
        val files = dir.listFiles()?.size ?: 0
        dir.deleteRecursively()
        Diag.log(TAG, "dewidebug ${id.value} its download is gone, so its $files saved caption file(s) are too")
    }

    private fun dirOf(id: MediaItemId): File = File(downloadDir, DownloadFileNames.currentCaptions(id))

    private suspend fun save(id: MediaItemId, picks: List<KeepPick>) {
        val dir = dirOf(id).apply { mkdirs() }
        val kept = mutableListOf<String>()
        picks.forEach { pick ->
            val line = fetchAndWrite(id, dir, pick)
            if (line != null) kept += line
        }
        if (kept.isEmpty()) {
            Vitals.add("captions.keepFailed")
            Diag.warn(TAG, "dewidebug ${id.value} none of its ${picks.size} chosen caption file(s) could be saved")
            return
        }
        File(dir, INDEX).writeText(kept.joinToString("\n"))
        val names = kept.map { it.substringBefore(FIELD) }.toSet()
        dir.listFiles()?.filter { it.name != INDEX && it.name !in names }?.forEach { it.delete() }
        Vitals.add("captions.filesKept", kept.size.toLong())
        Diag.log(TAG, "dewidebug ${id.value} kept ${kept.size} caption file(s) with its download: $names")
    }

    private suspend fun fetchAndWrite(id: MediaItemId, dir: File, pick: KeepPick): String? {
        val offer = pick.offer
        val body = when (val fetched = fetchText(offer.url)) {
            is FetchResult.Success -> fetched.body
            is FetchResult.Failure -> {
                Vitals.add("captions.fetchFailed")
                Diag.warn(
                    TAG,
                    "dewidebug ${id.value} the ${offer.describes} caption could not be fetched " +
                        "(${fetched.detail}, status ${fetched.httpStatus ?: "none"}); not kept",
                )
                return null
            }
        }
        val readable = readableAs(offer, body)
        if (readable == null) {
            Diag.warn(
                TAG,
                "dewidebug ${id.value} the ${offer.describes} caption came back as ${body.length} chars that are " +
                    "not ${offer.format.extension}; not kept",
            )
            return null
        }
        val text = readable.text
        val kind = if (offer.autoGenerated) AUTO else HUMAN
        val name = "${safe(offer.languageCode)}.$kind.${readable.format.extension}"
        return runCatching { File(dir, name).writeText(text) }
            .onFailure {
                Diag.warn(TAG, "dewidebug ${id.value} could not write $name", it)
            }
            .map {
                Diag.log(
                    TAG,
                    "dewidebug ${id.value} saved ${offer.describes} as $name, ${text.length} chars [${pick.role}]",
                )
                listOf(name, offer.languageCode, kind, offer.label, offer.url.value).joinToString(FIELD)
            }
            .getOrNull()
    }

    private suspend fun fetchText(url: HttpUrl): FetchResult = runCatching { fetcher.fetch(url) }
        .getOrElse { error ->
            if (error is CancellationException) throw error
            FetchResult.Failure(error.message ?: error::class.simpleName.orEmpty())
        }

    private data class Readable(val text: String, val format: OfferedFormat)

    private suspend fun readableAs(offer: CaptionOffer, body: String): Readable? = when (offer.format) {
        OfferedFormat.PODCAST_JSON -> withContext(parsing) {
            TranscriptParser.parse(body, TranscriptFormat.JSON).takeIf { it.isNotEmpty() }
                ?.let { Readable(it.toWebVtt(), OfferedFormat.VTT) }
        }
        OfferedFormat.VTT -> Readable(body, OfferedFormat.VTT).takeIf { "WEBVTT" in body }
        OfferedFormat.SRT, OfferedFormat.TTML -> Readable(body, offer.format).takeIf { body.isNotBlank() }
    }

    private fun trackOf(dir: File, line: String): SubtitleTrack? {
        val fields = line.split(FIELD)
        if (fields.size < INDEX_FIELDS) return null
        val language = fields[LANGUAGE_AT]
        val file = File(dir, fields[NAME_AT]).takeIf { it.isFile && it.length() > 0 } ?: return null
        val format = SubtitleFormat.fromExtension(file.extension) ?: return null
        val source = HttpUrl.parse(fields[URL_AT]) ?: return null
        return SubtitleTrack(
            languageCode = language,
            label = fields[LABEL_AT].ifBlank { displayName(language) },
            url = source,
            autoGenerated = fields[KIND_AT] == AUTO,
            format = format,
            savedPath = file.absolutePath,
        )
    }

    private fun displayName(language: String): String =
        Locale.forLanguageTag(language).getDisplayLanguage(Locale.ENGLISH).ifBlank { language }

    private fun safe(language: String): String = language.replace(UNSAFE, "").ifBlank { "und" }

    private companion object {
        const val TAG = "captions"
        const val INDEX = "index.txt"
        const val FIELD = "\t"
        const val AUTO = "auto"
        const val HUMAN = "human"
        const val INDEX_FIELDS = 5
        const val NAME_AT = 0
        const val LANGUAGE_AT = 1
        const val KIND_AT = 2
        const val LABEL_AT = 3
        const val URL_AT = 4
        val UNSAFE = Regex("""[^a-zA-Z0-9_-]""")
    }
}
