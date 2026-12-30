package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.io.File

internal object SubtitleFiles {

    /** The words, and not the list that names them: a device that shows none may read that too. */
    fun isText(what: String): Boolean = what.startsWith("subtitles/") && what.endsWith(".vtt")

    /** `0.m3u8` is the list for the first of [offered] and `0.vtt` its text. Null for one there is not. */
    fun part(
        name: String,
        mediaId: String,
        offered: List<CastSubtitleSource>,
        durationMs: Long,
        get: (String, String?) -> UpstreamReply,
    ): HttpReply? {
        val index = name.substringBeforeLast('.').toIntOrNull() ?: return null
        val config = offered.getOrNull(index) ?: return null
        return when (name.substringAfterLast('.')) {
            "m3u8" -> {
                val known = durationMs.takeIf { it > 0 }
                Diag.log(
                    "cast",
                    "dewidebug $mediaId: HLS subtitle playlist $index " +
                        "(${config.language ?: "no language"}) durationMs=${known ?: "unknown"}",
                )
                val list = HlsPlaylist.subtitleMedia("$index.vtt", known)
                HttpReply.Bytes(Http.OK, CastFormat.HLS_MIME, list.toByteArray(Charsets.UTF_8))
            }
            "vtt" -> reply(config, mediaId, get)
            else -> null
        }
    }

    fun reply(
        config: CastSubtitleSource,
        mediaId: String,
        get: (String, String?) -> UpstreamReply,
    ): HttpReply {
        val text = if (!config.location.startsWith("http")) {
            Diag.log("cast", "subtitles ${config.language} for $mediaId: from the film's own track")
            File(CastStreamServer.pathOf(config.location)).readText()
        } else {
            val reply = get(config.location, null)
            Diag.log("cast", "subtitles ${config.language} for $mediaId: upstream ${reply.status}")
            if (reply.status != Http.OK) {
                return HttpReply.Stream(reply.status, "text/vtt", reply.contentLength, emptyMap(), reply::body)
            }
            reply.body().use { it.readBytes() }.toString(Charsets.UTF_8)
        }
        val asVtt = if (text.trimStart('﻿').startsWith("WEBVTT")) {
            text
        } else {
            Diag.log("cast", "subtitles ${config.language} for $mediaId: SubRip text, made WebVTT for the TV")
            EmbeddedSubtitles.srtToVtt(text)
        }
        val cleaned = TvCaptions.clean(asVtt)
        Diag.log(
            "cast",
            "subtitles ${config.language} for $mediaId cleaned for the TV, placed at ${TvCaptions.SAFE_PLACE}: " +
                "cue settings removed ${cleaned.settingsRemoved.ifEmpty { "none" }}, " +
                "${cleaned.inlineTagsRemoved} word-timing tag(s) removed",
        )
        return HttpReply.Bytes(Http.OK, "text/vtt", cleaned.text.toByteArray(Charsets.UTF_8))
    }

    /** For a TV that is given the whole film: nearly every one that reads a file beside it reads this kind. */
    fun subRip(
        config: CastSubtitleSource,
        mediaId: String,
        get: (String, String?) -> UpstreamReply,
    ): HttpReply = when (val vtt = reply(config, mediaId, get)) {
        is HttpReply.Bytes -> vtt.copy(type = SUB_RIP, body = subRipOf(vtt.body.toString(Charsets.UTF_8)).toByteArray())
        is HttpReply.Stream -> vtt
    }

    fun subRipOf(vtt: String): String = vtt.replace("\r\n", "\n").split(BLANK_LINES).mapNotNull(::cueOf)
        .mapIndexed { i, cue -> "${i + 1}\n$cue\n" }
        .joinToString("\n")

    private fun cueOf(block: String): String? {
        val lines = block.lines()
        val at = lines.indexOfFirst { "-->" in it }
        if (at < 0) return null
        val times = TIME.findAll(lines[at]).take(2).map { time ->
            val (hours, rest) = time.destructured
            "${hours.ifEmpty { "00:" }}${rest.replace('.', ',')}"
        }.toList()
        val text = lines.drop(at + 1).joinToString("\n") { it.replace(NOT_IN_SUB_RIP, "").plain() }.trim()
        return if (times.size < 2 || text.isEmpty()) null else "${times[0]} --> ${times[1]}\n$text"
    }

    private fun String.plain(): String =
        listOf("&lt;" to "<", "&gt;" to ">", "&nbsp;" to " ", "&lrm;" to "", "&rlm;" to "", "&amp;" to "&")
            .fold(this) { text, (from, to) -> text.replace(from, to) }

    const val SUB_RIP = "text/srt"
    private val BLANK_LINES = Regex("\n{2,}")
    private val TIME = Regex("(\\d{2,}:(?=\\d{2}:))?(\\d{2}:\\d{2}\\.\\d{3})")
    private val NOT_IN_SUB_RIP = Regex("<(?!/?[biu]>)[^>]*>")
}

/** The ones that are switched on. */
internal val CastItem.subtitlesOn: CastSubtitleSource?
    get() = HlsPlaylist.defaultSubtitleIndex(subtitles, defaultSubtitleLanguage)?.let(subtitles::get)
