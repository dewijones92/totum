package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.MarkupText
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal class LiveRelay(
    private val label: String,
    manifest: String,
    publishedAtMs: Long = System.currentTimeMillis(),
    private val now: () -> Long = System::currentTimeMillis,
    private val upstream: (String, String?) -> UpstreamReply = Upstream::get,
) {
    private val bases = mutableListOf<String>()
    private val relayed = AtomicInteger()
    private val heads = ConcurrentHashMap<Int, ByteArray>()

    val manifest: String = MEDIA.replace(manifest) { found ->
        bases += MarkupText.plain(found.groupValues[1])
        "media=\"live/${bases.size - 1}/\$Number\$\""
    }

    val hls: LiveAsHls? = LiveAsHls.of(manifest, publishedAtMs)

    @Volatile
    var soundOnly = false

    fun reply(what: String): HttpReply {
        if (what == "live.mpd") return HttpReply.Bytes(Http.OK, Http.MPD, manifest.toByteArray())
        if (what.endsWith(".m3u8")) return playlist(what)
        val parts = what.removePrefix("live/").split('/')
        val index = parts.getOrNull(0)?.toIntOrNull()
        val name = parts.getOrNull(1).orEmpty()
        val number = name.removeSuffix(LiveAsHls.PIECE).toLongOrNull()
        val base = index?.let { if (name.endsWith(LiveAsHls.PIECE)) hls?.trackAt(it)?.address else bases.getOrNull(it) }
        return when {
            index != null && name == LiveAsHls.INIT -> head(index) ?: missing(what)
            base == null || number == null -> missing(what)
            else -> piece(base, number, parts[0])
        }
    }

    private fun missing(what: String) =
        HttpReply.Bytes(Http.NOT_FOUND, "text/plain", "no live segment $what".toByteArray())

    private fun playlist(what: String): HttpReply {
        val text = if (what == LiveAsHls.ENTRY) {
            hls?.master(withPicture = !soundOnly)
        } else {
            what.removePrefix("live/").removeSuffix(".m3u8").toIntOrNull()?.let { hls?.media(it, now()) }
        }
        return text?.let { HttpReply.Bytes(Http.OK, CastFormat.HLS_MIME, it.toByteArray(), NOT_KEPT) } ?: missing(what)
    }

    private fun head(index: Int): HttpReply? {
        val bytes = heads[index] ?: hls?.trackAt(index)?.let(::headOf)?.also { heads[index] = it } ?: return null
        return HttpReply.Bytes(Http.OK, "video/mp4", bytes)
    }

    private fun headOf(track: LiveAsHls.Track): ByteArray? {
        val (address, span) = track.init ?: ("${track.address}${track.first}" to null)
        val reply = upstream(address, span?.let { "bytes=${it.dash}" })
        val bytes = reply.body().use { it.readBytes() }
        val head = if (span == null) PieceHead.of(bytes) else bytes
        Diag.log(
            "cast",
            "dewidebug live $label: how ${track.codecs} is put together, from " +
                "${if (span == null) "the first piece" else "its own part"}: ${reply.status}, " +
                "${head?.size ?: "not found in"} ${if (head == null) "${bytes.size} bytes" else "bytes"}",
        )
        return head?.takeUnless { reply.failed }
    }

    private fun piece(base: String, number: Long, rep: String): HttpReply {
        val asked = System.currentTimeMillis()
        val answer = upstream("$base$number", null)
        val n = relayed.incrementAndGet()
        if (n <= LOG_FIRST || n % LOG_EVERY == 0 || answer.failed) {
            Diag.log(
                "cast",
                "live $label segment #$n (sq=$number, rep $rep): upstream ${answer.status} " +
                    "in ${System.currentTimeMillis() - asked}ms",
            )
        }
        return HttpReply.Stream(
            answer.status,
            answer.contentType,
            answer.contentLength,
            emptyMap(),
            answer::body
        )
    }

    companion object {
        private val MEDIA = Regex("""media="([^"]*?&amp;sq=)\${'$'}Number\${'$'}"""")
        private val NOT_KEPT = mapOf("Cache-Control" to "no-cache")
        private const val LOG_FIRST = 3
        private const val LOG_EVERY = 25
    }
}

internal class LiveCasts {
    private val relays = ConcurrentHashMap<String, LiveRelay>()

    fun open(label: String, manifest: String, base: String, token: String): String {
        relays[token] = LiveRelay(label, manifest)
        Diag.log("cast", "$label is live: the TV gets Totum's live manifest, segments relayed as they are")
        return "$base/c/$token/live.mpd"
    }

    /** Null when nothing of it can go as HLS. */
    fun openAsHls(item: CastItem, manifest: String, base: String, token: String): String? {
        val publishedAtMs = LocalManifests.publishedAtMs(item.uri) ?: System.currentTimeMillis()
        val relay = LiveRelay(item.mediaId, manifest, publishedAtMs)
        val hls = relay.hls
        if (hls == null || !(hls.hasPicture || item.listening)) {
            Diag.log(
                "cast",
                "dewidebug ${item.mediaId}: this live stream has nothing HLS carries " +
                    "[sound=${hls != null} picture=${hls?.hasPicture ?: "not looked at"}]",
            )
            return null
        }
        relay.soundOnly = item.listening
        relays[token] = relay
        Diag.log(
            "cast",
            "dewidebug ${item.mediaId} is live: given as HLS playlists over the same pieces " +
                "[soundOnly=${item.listening}]",
        )
        return "$base/c/$token/${LiveAsHls.ENTRY}"
    }

    fun replyTo(request: HttpRequest): HttpReply? {
        val parts = request.path.substringBefore('?').trim('/').split('/')
        val relay = parts.getOrNull(1)?.let(relays::get) ?: return null
        return relay.reply(parts.drop(2).joinToString("/"))
    }

    fun clear() = relays.clear()
}
