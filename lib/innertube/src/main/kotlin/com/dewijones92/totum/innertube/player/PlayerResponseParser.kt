package com.dewijones92.totum.innertube.player

import com.dewijones92.totum.common.FeedDates
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.StatedLoudness
import com.dewijones92.totum.common.SubtitleFormat
import com.dewijones92.totum.common.SubtitleTrack
import com.dewijones92.totum.common.formatViewCount
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.net.URLDecoder
import java.time.Instant
import java.util.Base64

/**
 * Reads a `/player` response into [StreamingData].
 *
 * Keeps formats that have NO url, unlike every URL extractor — that is the whole point.
 * They are what YouTube offers over SABR, and the app needs to know they exist even while
 * it cannot fetch them.
 *
 * Both format lists are read and merged: `formats` holds the legacy muxed streams (itag 18
 * and friends) and `adaptiveFormats` the separate video/audio ones. A video restricted to
 * SABR keeps exactly one entry in the first list and a full ladder, all URL-less, in the
 * second — which is how a 1080p video ends up playing at 360p.
 */
@Suppress("TooManyFunctions")
public object PlayerResponseParser {

    private val json = Json { ignoreUnknownKeys = true }

    private const val PADDING = 4
    private const val LIVE_STREAM_OFFLINE = "LIVE_STREAM_OFFLINE"
    private const val STATUS_LOGGED_CHARS = 600

    public fun parse(body: String, describedBy: WatchNextDetails? = null): PlayerResult {
        val root = runCatching { json.parseToJsonElement(body) as? JsonObject }.getOrNull()
            ?: return PlayerResult.Failure("Unparseable player response")

        val status = (root["playabilityStatus"] as? JsonObject)
        when (val state = status?.stringAt("status")) {
            null, "OK" -> Unit
            // The details are kept even though the streams are refused, and that is the point.
            // A refusal still describes the video perfectly — title, author, length — while the
            // signed-in TV response that CAN supply streams carries none of that (measured
            // 2026-08-01: its videoDetails holds ids, length and a thumbnail, nothing readable).
            // Between them there is a whole video; discarding this half left the other one
            // unusable.
            else -> return PlayerResult.Unplayable(
                listOfNotNull(state, status.stringAt("reason")).joinToString(": "),
                details = root.details(describedBy),
                upcoming = root.upcomingLive(status, state),
            )
        }

        val streaming = root["streamingData"] as? JsonObject
            ?: return PlayerResult.Failure("Player response carried no streamingData")
        if ((root["videoDetails"] as? JsonObject)?.get("isLiveContent")?.jsonPrimitive?.booleanOrNull == true) {
            com.dewijones92.totum.common.Diag.log(
                "resolve",
                "dewidebug live player response streamingData keys=${streaming.keys.sorted()} " +
                    "live=${(root["videoDetails"] as? JsonObject)?.get("isLive")}",
            )
        }
        val formats = listOf("formats", "adaptiveFormats")
            .flatMap { key -> (streaming[key] as? JsonArray).orEmpty() }
            .mapNotNull { (it as? JsonObject)?.toFormat() }

        return PlayerResult.Success(
            StreamingData(
                formats = formats,
                serverAbrStreamingUrl = streaming.stringAt("serverAbrStreamingUrl")?.let(HttpUrl::parse),
                liveManifestUrl = streaming.stringAt("hlsManifestUrl")?.let(HttpUrl::parse),
                ustreamerConfig = root.ustreamerConfig(),
            ),
            details = root.details(describedBy),
            subtitles = root.captionTracks(),
            accountStartMs = root.accountStartMs(),
            loudness = root.loudness(streaming),
        )
    }

    private fun JsonObject.loudness(streaming: JsonObject): List<StatedLoudness> {
        val perTrack = (streaming["adaptiveFormats"] as? JsonArray).orEmpty()
            .mapNotNull { it as? JsonObject }
            .filter { it.stringAt("mimeType")?.startsWith("audio/") == true }
            .mapNotNull { it.statedLoudness() }
        val ofTheVideo = (this["playerConfig"] as? JsonObject)?.get("audioConfig") as? JsonObject
        return perTrack.ifEmpty { listOfNotNull(ofTheVideo?.statedLoudness()) }
    }

    private fun JsonObject.statedLoudness(): StatedLoudness? {
        val absolute = (this["trackAbsoluteLoudnessLkfs"] as? JsonPrimitive)?.doubleOrNull
        val relative = (this["loudnessDb"] as? JsonPrimitive)?.doubleOrNull
        return if (absolute == null && relative == null) null else StatedLoudness(absolute, relative)
    }

    private fun JsonObject.upcomingLive(status: JsonObject, state: String): UpcomingLive? {
        val reason = status.stringAt("reason")
        val slate = (status["liveStreamability"] as? JsonObject)?.get("liveStreamabilityRenderer")
            .let { it as? JsonObject }?.get("offlineSlate")
            .let { it as? JsonObject }?.get("liveStreamOfflineSlateRenderer") as? JsonObject
        val upcoming = state == LIVE_STREAM_OFFLINE || slate != null || UpcomingLive.soundsLikeOne(reason)
        if (!upcoming) return null
        val scheduled = slate?.stringAt("scheduledStartTime")?.toLongOrNull()?.let(Instant::ofEpochSecond)
            ?: broadcastStart()
        com.dewijones92.totum.common.Diag.log(
            "resolve",
            "dewidebug upcoming live: status=$state reason=\"${reason ?: "none"}\" offlineSlate=${slate != null} " +
                "scheduled=${scheduled ?: "not given"} " +
                "playabilityStatus=${status.toString().take(STATUS_LOGGED_CHARS)}",
        )
        return UpcomingLive(scheduled, listOfNotNull(state, reason).joinToString(": "))
    }

    private fun JsonObject.broadcastStart(): Instant? =
        (
            ((this["microformat"] as? JsonObject)?.get("playerMicroformatRenderer") as? JsonObject)
                ?.get("liveBroadcastDetails") as? JsonObject
            )?.stringAt("startTimestamp")
            ?.let(FeedDates::parse)

    private fun JsonObject.accountStartMs(): Long? {
        val start = ((this["playerConfig"] as? JsonObject)?.get("playbackStartConfig") as? JsonObject) ?: return null
        val millis = (start["startPosition"] as? JsonObject)?.stringAt("streamTimeMillis")?.toLongOrNull()
        return millis ?: start["startSeconds"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()?.times(MS_PER_SECOND)
    }

    private fun JsonObject.details(describedBy: WatchNextDetails?): PlayerDetails? =
        (this["videoDetails"] as? JsonObject)?.toDetails(describedBy)
            ?.let { details ->
                val stamp = microformatStamp()
                details.copy(
                    publishedAt = stamp?.let(FeedDates::parse),
                    publishedOn = stamp?.take(ISO_DATE_LENGTH)
                        ?.let { runCatching { java.time.LocalDate.parse(it) }.getOrNull() }
                        ?: describedBy?.publishedOn,
                    publishedAgo = describedBy?.publishedAgo,
                    viewsText = viewsOf(describedBy),
                )
            }

    private fun JsonObject.viewsOf(describedBy: WatchNextDetails?): String? =
        (this["videoDetails"] as? JsonObject)?.stringAt("viewCount")?.toLongOrNull()?.let(::formatViewCount)
            ?: describedBy?.viewsText

    private fun JsonObject.microformatStamp(): String? =
        ((this["microformat"] as? JsonObject)?.get("playerMicroformatRenderer") as? JsonObject)
            ?.let { it.stringAt("publishDate") ?: it.stringAt("uploadDate") }

    private fun JsonObject.toDetails(describedBy: WatchNextDetails?): PlayerDetails? {
        val videoId = stringAt("videoId") ?: return null
        val title = stringAt("title") ?: describedBy?.title ?: return null
        return PlayerDetails(
            videoId = videoId,
            title = title,
            author = stringAt("author") ?: describedBy?.author,
            channelId = stringAt("channelId") ?: describedBy?.channelId,
            // A string in the response, and absent for a live stream.
            lengthSeconds = stringAt("lengthSeconds")?.toLongOrNull()?.takeIf { it > 0 },
            thumbnailUrl = bestThumbnailUrl(),
            description = stringAt("shortDescription") ?: describedBy?.description,
            isLive = this["isLiveContent"]?.jsonPrimitive?.booleanOrNull == true,
        )
    }

    /** The largest thumbnail offered; they arrive smallest-first. */
    private fun JsonObject.bestThumbnailUrl(): HttpUrl? =
        ((this["thumbnail"] as? JsonObject)?.get("thumbnails") as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.stringAt("url") }
            ?.lastOrNull()
            ?.let(HttpUrl::parse)

    /**
     * Caption tracks, asked for as WebVTT.
     *
     * YouTube hands out `fmt=srv3` — its own XML — which nothing in Media3 renders. The same
     * endpoint serves WebVTT for the asking, so the format is asked for in the URL rather than a
     * converter being written. See [askingForVtt]: this used to be a `replace` of `fmt=srv3`, which
     * did nothing when the `baseUrl` carried no `fmt` — which it usually does not.
     *
     * An auto-generated track is marked by a `vssId` beginning `a.`, which is worth surfacing
     * because auto captions are wrong often enough to want to know.
     */
    private fun JsonObject.captionTracks(): List<SubtitleTrack> {
        val tracks = (
            (this["captions"] as? JsonObject)
                ?.get("playerCaptionsTracklistRenderer") as? JsonObject
            )
            ?.get("captionTracks") as? JsonArray
            ?: return emptyList()
        return tracks.mapNotNull { entry ->
            val track = entry as? JsonObject ?: return@mapNotNull null
            val base = track.stringAt("baseUrl") ?: return@mapNotNull null
            val language = track.stringAt("languageCode") ?: return@mapNotNull null
            val auto = track.stringAt("vssId")?.startsWith("a.") == true
            val name = ((track["name"] as? JsonObject)?.get("runs") as? JsonArray)
                ?.mapNotNull { (it as? JsonObject)?.stringAt("text") }
                ?.joinToString("")
                ?.ifBlank { null }
                ?: language
            SubtitleTrack(
                languageCode = language,
                label = if (auto && !name.contains(AUTO_MARK, ignoreCase = true)) "$name ($AUTO_MARK)" else name,
                url = HttpUrl.parse(askingForVtt(base)) ?: return@mapNotNull null,
                autoGenerated = auto,
                format = SubtitleFormat.VTT,
            )
        }
    }

    private fun JsonObject.toFormat(): PlayableFormat? {
        val itag = this["itag"]?.jsonPrimitive?.longOrNull?.toInt() ?: return null
        return PlayableFormat(
            itag = itag,
            mimeType = stringAt("mimeType"),
            height = this["height"]?.jsonPrimitive?.longOrNull?.toInt(),
            width = this["width"]?.jsonPrimitive?.longOrNull?.toInt(),
            bitrate = this["bitrate"]?.jsonPrimitive?.longOrNull,
            url = stringAt("url")?.let(HttpUrl::parse),
            lastModified = stringAt("lastModified")?.toLongOrNull(),
            xtags = stringAt("xtags"),
            fps = this["fps"]?.jsonPrimitive?.longOrNull?.toInt(),
            contentLength = stringAt("contentLength")?.toLongOrNull(),
            cipher = stringAt("signatureCipher")?.takeIf { stringAt("url") == null }?.let(::signatureCipher),
            initRange = (this["initRange"] as? JsonObject)?.let { range ->
                val start = range.stringAt("start")?.toLongOrNull()
                val end = range.stringAt("end")?.toLongOrNull()
                if (start != null && end != null) start..end else null
            },
            targetDurationSec = this["targetDurationSec"]?.jsonPrimitive?.longOrNull?.toInt(),
        )
    }

    private fun signatureCipher(encoded: String): SignatureCipher? {
        val fields = encoded.split('&').mapNotNull { pair ->
            val (key, value) = pair.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            key to URLDecoder.decode(value, Charsets.UTF_8)
        }.toMap()
        return SignatureCipher(
            signature = fields["s"] ?: return null,
            parameter = fields["sp"] ?: "signature",
            url = fields["url"]?.let(HttpUrl::parse) ?: return null,
        )
    }

    /**
     * The SABR config, base64url-DECODED.
     *
     * YouTube writes it base64url without padding, which `Base64.getUrlDecoder` rejects, so the
     * padding is restored first. Getting this wrong yields a config the server calls malformed,
     * which is indistinguishable from not sending one.
     */
    private fun JsonObject.ustreamerConfig(): ByteArray? {
        val encoded = (this["playerConfig"] as? JsonObject)
            ?.let { it["mediaCommonConfig"] as? JsonObject }
            ?.let { it["mediaUstreamerRequestConfig"] as? JsonObject }
            ?.stringAt("videoPlaybackUstreamerConfig")
            ?: return null
        val padded = encoded + "=".repeat((PADDING - encoded.length % PADDING) % PADDING)
        return runCatching { Base64.getUrlDecoder().decode(padded) }.getOrNull()
    }

    private fun JsonObject.stringAt(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull?.ifBlank { null }
}

/**
 * The same caption URL, asking for WebVTT whatever it asked for before.
 *
 * `replace("fmt=srv3", "fmt=vtt")` was a silent no-op on a `baseUrl` with no `fmt` — which is what
 * the InnerTube player response hands out — so the app declared its track `text/vtt` and YouTube
 * served srv3 XML. Media3 then failed the load with `contentIsMalformed=true`, twice per play,
 * which is why captions never appeared on that route. Proven by the app's own instrumentation in CI
 * run 35525069446: `declared=text/vtt asks=no fmt`.
 */
internal fun askingForVtt(base: String): String {
    val withoutFmt = base
        .replace(Regex("""([?&])fmt=[^&]*&"""), "$1")
        .replace(Regex("""[?&]fmt=[^&]*$"""), "")
    val separator = if ("?" in withoutFmt) "&" else "?"
    return "$withoutFmt$separator$FMT_VTT"
}

private const val FMT_VTT = "fmt=vtt"

private const val AUTO_MARK = "auto-generated"

private const val MS_PER_SECOND = 1_000L

private const val ISO_DATE_LENGTH = 10
