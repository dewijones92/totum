package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import java.net.InetAddress

public object LocalManifests {
    private class Published(val manifest: String, val atMs: Long)

    private val manifests = object : LinkedHashMap<String, Published>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Published>?) = size > KEPT
    }
    private val server = CastHttpServer(::reply, InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1)))

    public fun publish(id: String, manifest: String): HttpUrl {
        synchronized(manifests) { manifests[id] = Published(manifest, System.currentTimeMillis()) }
        val port = server.start(PORT)
        return HttpUrl.of("http://127.0.0.1:$port/live/$id.mpd").also {
            Diag.log("live", "manifest for $id published at $it (${manifest.length} chars)")
        }
    }

    public fun isLive(url: String?): Boolean = url != null && (
        servesManifest(url) || url.contains("/hls_variant/") || url.contains("yt_live_broadcast")
        )

    public fun servesManifest(url: String): Boolean = url.startsWith("http://127.0.0.1:") && url.contains("/live/")

    internal fun manifestAt(url: String): String? = published(url)?.manifest

    internal fun publishedAtMs(url: String): Long? = published(url)?.atMs

    private fun published(url: String): Published? {
        if (!servesManifest(url)) return null
        val id = url.substringAfter("/live/").substringBefore('?').removeSuffix(".mpd")
        return synchronized(manifests) { manifests[id] }
    }

    private fun reply(request: HttpRequest): HttpReply {
        val id = request.path.substringBefore('?').trim('/').removePrefix("live/").removeSuffix(".mpd")
        val manifest = synchronized(manifests) { manifests[id] }?.manifest
            ?: return HttpReply.Bytes(Http.NOT_FOUND, "text/plain", "no manifest for $id".toByteArray()).also {
                Diag.warn("live", "asked for a manifest nobody published: ${request.path}")
            }
        return HttpReply.Bytes(Http.OK, Http.MPD, manifest.toByteArray())
    }

    private const val PORT = 8766
    private const val KEPT = 32
}
