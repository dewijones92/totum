package com.dewijones92.totum.cli.serve.jellyfin

import com.dewijones92.totum.cli.serve.filing.Jellyfin
import com.dewijones92.totum.cli.serve.targets.StreamCaptions
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.jellyfin.JELLYFIN_ID
import com.dewijones92.totum.data.jellyfin.JellyfinItem
import com.dewijones92.totum.data.jellyfin.JellyfinKind
import com.dewijones92.totum.data.jellyfin.JellyfinListing
import com.dewijones92.totum.data.targets.NoCaptions
import com.dewijones92.totum.playback.cast.CaptionPick
import com.dewijones92.totum.playback.cast.CastSubtitleSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.Response
import java.net.URLEncoder

internal class JellyfinFailure(message: String) : RuntimeException(message)

internal fun jellyfinSubtitleLookup(jellyfin: Jellyfin?): (suspend (String) -> StreamCaptions)? {
    val browse = jellyfin?.let(::JellyfinBrowse) ?: return null
    return { id -> withContext(Dispatchers.IO) { browse.castSubtitles(id) } }
}

internal class Page(val items: List<JellyfinItem>, val total: Int?, val returned: Int)

internal class JellyfinBrowse(private val jellyfin: Jellyfin) {

    fun listing(parent: String?, start: Int = 0): JellyfinListing {
        val where = "${parent ?: "top level"} from $start"
        val path = (if (parent == null) TOP_LEVEL else children(parent)) + "&Limit=$PAGE&StartIndex=$start"
        val body = jellyfin.get(path)
        if (body == null) {
            Diag.warn("jellyfin", "browse $where: Jellyfin did not answer")
            throw JellyfinFailure("❌ Jellyfin did not answer")
        }
        val page = parsePage(body)
        if (page == null) {
            Diag.warn("jellyfin", "browse $where: the answer was not a library listing: ${body.take(LOGGED)}")
            throw JellyfinFailure("❌ Jellyfin's answer was not a library listing (is its key right?)")
        }
        val items = page.items
        val total = page.total
        val end = start + page.returned
        val next = end.takeIf { page.returned > 0 && total != null && it < total }
        Diag.log("jellyfin", "browse $where: ${items.size} item(s) of ${total ?: "an unknown number"}, next=$next")
        return JellyfinListing(
            parent,
            if (parent == null) "🎞️ Films and series" else titleOf(items),
            items,
            total,
            next,
        )
    }

    fun search(term: String): JellyfinListing {
        val path = "/Items?Recursive=true&IncludeItemTypes=Movie,Series,Episode&SortBy=SortName&Fields=$FIELDS" +
            "&Limit=$SEARCH_LIMIT&SearchTerm=${URLEncoder.encode(term, Charsets.UTF_8).replace("+", "%20")}"
        val body = jellyfin.get(path)
        if (body == null) {
            Diag.warn("jellyfin", "search \"$term\": Jellyfin did not answer")
            throw JellyfinFailure("❌ Jellyfin did not answer")
        }
        val page = parsePage(body)
        if (page == null) {
            Diag.warn("jellyfin", "search \"$term\": the answer was not a library listing: ${body.take(LOGGED)}")
            throw JellyfinFailure("❌ Jellyfin's answer was not a library listing (is its key right?)")
        }
        Diag.log(
            "jellyfin",
            "search \"$term\": ${page.items.size} item(s) of ${page.total ?: "an unknown number"} " +
                "(${page.items.count { it.kind == JellyfinKind.MOVIE }} film(s), " +
                "${page.items.count { it.kind == JellyfinKind.SERIES }} series, " +
                "${page.items.count { it.kind == JellyfinKind.EPISODE }} episode(s))",
        )
        return JellyfinListing(null, "🔎 $term", page.items, page.total, null, search = term)
    }

    fun open(id: String, range: String?): Response? = jellyfin.open("/Videos/$id/stream?static=true", range)

    fun castSubtitles(id: String): StreamCaptions {
        if (!JELLYFIN_ID.matches(id)) {
            Diag.warn("jellyfin", "subtitle lookup refused: not an item id")
            return StreamCaptions(whyNone = NoCaptions.NOT_ANSWERED)
        }
        val body = jellyfin.get("/Items?Ids=$id&Fields=$FIELDS")
        if (body == null) {
            Diag.warn("jellyfin", "dewidebug subtitles for $id: Jellyfin did not answer, so none are offered")
            return StreamCaptions(whyNone = NoCaptions.NOT_ANSWERED)
        }
        val source = runCatching { firstSource(body) }.getOrNull()
        if (source == null) {
            Diag.warn("jellyfin", "dewidebug subtitles for $id: no media source in Jellyfin's answer; none offered")
            return StreamCaptions(whyNone = NoCaptions.NOT_ANSWERED)
        }
        val streams = source.streams
        val usable = streams.filter { it.text }
        val summary = streams.joinToString { stream ->
            val kind = if (stream.text) "text" else "picture, skipped"
            "#${stream.index} ${stream.language ?: "?"} ${stream.codec ?: "?"} $kind"
        }
        Diag.log(
            "jellyfin",
            "dewidebug subtitles for $id: ${streams.size} subtitle stream(s) in source ${source.id}: " +
                "[$summary]; offering ${usable.size} to the TV",
        )
        val tracks = usable.map { stream ->
            CastSubtitleSource(
                jellyfin.subtitleUrl(id, source.id, stream.index),
                stream.language,
                stream.label,
            )
        }
        return StreamCaptions(
            tracks,
            when {
                tracks.isNotEmpty() -> null
                streams.isEmpty() -> NoCaptions.NONE_IN_THE_FILM
                else -> NoCaptions.PICTURE_ONLY
            },
        )
    }

    private class SubtitleStream(
        val index: Int,
        val language: String?,
        val codec: String?,
        val label: String?,
        val text: Boolean,
    )

    private class MediaSource(val id: String, val streams: List<SubtitleStream>)

    fun image(id: String): Response? = jellyfin.open("/Items/$id/Images/Primary?maxHeight=$POSTER_HEIGHT&quality=90")

    private fun children(parent: String): String =
        "/Items?ParentId=$parent&SortBy=ParentIndexNumber,IndexNumber,SortName&Fields=$FIELDS"

    private fun titleOf(items: List<JellyfinItem>): String {
        val first = items.firstOrNull() ?: return "📭 Nothing here"
        return when (first.kind) {
            JellyfinKind.SEASON -> "📺 ${first.seriesName ?: "Seasons"}"
            JellyfinKind.EPISODE -> "📁 ${first.seriesName ?: "Episodes"}"
            else -> "📁 Folder"
        }
    }

    companion object {
        private const val FIELDS = "Overview,ProductionYear,MediaSources,SeriesName"
        private const val TOP_LEVEL =
            "/Items?Recursive=true&IncludeItemTypes=Movie,Series&SortBy=SortName&Fields=$FIELDS"
        private const val TICKS_PER_MS = 10_000L
        private const val POSTER_HEIGHT = 480

        private const val PAGE = 100
        private const val SEARCH_LIMIT = 50
        private const val LOGGED = 200

        fun parse(body: String): List<JellyfinItem> = parsePage(body)?.items.orEmpty()

        private val SOURCE_ID = Regex("[0-9A-Za-z_-]{1,64}")

        private fun firstSource(body: String): MediaSource? {
            val item = Json.parseToJsonElement(body).jsonObject["Items"]?.jsonArray?.firstOrNull() as? JsonObject
            val source = item?.get("MediaSources")?.jsonArray?.firstOrNull() as? JsonObject ?: return null
            val id = source.text("Id")?.takeIf { SOURCE_ID.matches(it) } ?: return null
            val streams = source["MediaStreams"]?.jsonArray.orEmpty().mapNotNull { element ->
                val stream = element as? JsonObject ?: return@mapNotNull null
                if (stream.text("Type") != "Subtitle") return@mapNotNull null
                val index = stream.number("Index")?.toInt() ?: return@mapNotNull null
                val language = stream.text("Language")?.let(CaptionPick::normal)?.ifEmpty { null }
                SubtitleStream(
                    index = index,
                    language = language,
                    codec = stream.text("Codec"),
                    label = stream.text("DisplayTitle") ?: stream.text("Title") ?: language,
                    text = stream["IsTextSubtitleStream"]?.jsonPrimitive?.booleanOrNull == true,
                )
            }
            return MediaSource(id, streams)
        }

        fun parsePage(body: String): Page? {
            val root = runCatching { Json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
            val items = root["Items"]?.jsonArray ?: return null
            val total = root["TotalRecordCount"]?.jsonPrimitive?.intOrNull
            return Page(items.mapNotNull { (it as? JsonObject)?.let(::itemOf) }, total, items.size)
        }

        private fun itemOf(obj: JsonObject): JellyfinItem? {
            val id = obj.text("Id") ?: return null
            val name = obj.text("Name") ?: return null
            val kind = when (obj.text("Type")) {
                "Movie" -> JellyfinKind.MOVIE
                "Series" -> JellyfinKind.SERIES
                "Season" -> JellyfinKind.SEASON
                "Episode" -> JellyfinKind.EPISODE
                else -> JellyfinKind.OTHER
            }
            return JellyfinItem(
                id = id,
                name = name,
                kind = kind,
                overview = obj.text("Overview"),
                year = obj.number("ProductionYear")?.toInt(),
                runtimeMs = obj.number("RunTimeTicks")?.div(TICKS_PER_MS),
                seriesName = obj.text("SeriesName"),
                seasonNumber = if (kind == JellyfinKind.EPISODE) obj.number("ParentIndexNumber")?.toInt() else null,
                episodeNumber = if (kind == JellyfinKind.EPISODE) obj.number("IndexNumber")?.toInt() else null,
                container = obj.text("Container"),
                video = videoOf(obj),
            )
        }

        private fun JsonObject.text(key: String): String? =
            (this[key] as? JsonElement)?.takeIf { it !is kotlinx.serialization.json.JsonNull }
                ?.jsonPrimitive?.contentOrNull?.ifBlank { null }

        private fun JsonObject.number(key: String): Long? =
            this[key]?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.jsonPrimitive
                ?.let { it.longOrNull ?: it.intOrNull?.toLong() }
    }
}
