package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.control.UpnpXml
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

internal class RendererEvents(
    private val clock: () -> Long,
    private val post: (URI, List<String>, ByteArray) -> Int = { to, headers, body ->
        postNotice(to, headers, body)
    },
) {
    private class Listener(val id: String, val service: RendererService, val sender: Sender, val at: URI) {
        @Volatile var untilMs = 0L
        var told: String? = null
        var count = 0L
        var misses = 0
    }

    class Subscribed(val id: String, val seconds: Int)

    private val listeners = LinkedHashMap<String, Listener>()
    private val isDue = AtomicBoolean()
    private val worker: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { work ->
        Thread(work, "tv-dlna-events").apply { isDaemon = true }
    }

    fun subscribe(service: RendererService, sender: Sender, at: URI, seconds: Int): Subscribed? {
        val listener = Listener("uuid:${UUID.randomUUID()}", service, sender, at)
        listener.untilMs = clock() + seconds * MS_PER_S
        val isRoom = synchronized(listeners) {
            forgetOld()
            val fromThere = listeners.values.count { it.sender.address == sender.address }
            val fits = listeners.size < MOST && fromThere < MOST_FROM_ONE
            if (fits) listeners[listener.id] = listener
            fits
        }
        Diag.log(TAG, "dewidebug ${sender.address} wants to hear about ${service.name}: room=$isRoom")
        if (!isRoom) return null
        somethingChanged()
        return Subscribed(listener.id, seconds)
    }

    fun renew(id: String, sender: Sender, seconds: Int): Subscribed? = synchronized(listeners) {
        forgetOld()
        val listener = listeners[id]?.takeIf { it.sender.address == sender.address } ?: return null
        listener.untilMs = clock() + seconds * MS_PER_S
        Subscribed(id, seconds)
    }

    fun unsubscribe(id: String, sender: Sender): Boolean = synchronized(listeners) {
        val isTheirs = listeners[id]?.sender?.address == sender.address
        if (isTheirs) listeners.remove(id)
        isTheirs
    }

    fun somethingChanged() {
        if (synchronized(listeners) { listeners.isEmpty() } || !isDue.compareAndSet(false, true)) return
        try {
            worker.schedule(Runnable { tellAll() }, TOGETHER_MS, TimeUnit.MILLISECONDS)
        } catch (e: RejectedExecutionException) {
            Diag.log(TAG, "dewidebug nobody is told any more, the renderer has stopped: ${e.message}")
        }
    }

    fun stop() {
        worker.shutdownNow()
        synchronized(listeners) { listeners.clear() }
    }

    private fun tellAll() {
        isDue.set(false)
        val now = synchronized(listeners) {
            forgetOld()
            listeners.values.toList()
        }
        now.forEach(::tell)
    }

    @Suppress("TooGenericExceptionCaught")
    private fun tell(listener: Listener) {
        try {
            val news = listener.service.tells(listener.sender).joinToString("") { (name, value) ->
                "<e:property><$name>${UpnpXml.escape(value)}</$name></e:property>"
            }
            if (news == listener.told) return
            val body = "<?xml version=\"1.0\"?><e:propertyset xmlns:e=\"urn:schemas-upnp-org:event-1-0\">" +
                "$news</e:propertyset>"
            val status = post(listener.at, headersFor(listener), body.toByteArray())
            listener.told = news
            listener.count = if (listener.count == LAST_COUNT) 1 else listener.count + 1
            listener.misses = 0
            if (status !in OK) Diag.log(TAG, "dewidebug ${listener.sender.address} answered an event with HTTP $status")
        } catch (e: IOException) {
            missed(listener, e)
        } catch (e: RuntimeException) {
            Diag.warn(TAG, "dewidebug an event for ${listener.sender.address} could not be made", e)
        }
    }

    private fun missed(listener: Listener, why: IOException) {
        listener.misses++
        val isGone = listener.misses >= MOST_MISSES
        if (isGone) synchronized(listeners) { listeners.remove(listener.id) }
        Diag.log(
            TAG,
            "dewidebug ${listener.sender.address} did not take an event (${why.message}), miss ${listener.misses}" +
                if (isGone) ", so it is told nothing more" else "",
        )
        if (!isGone) somethingChanged()
    }

    private fun headersFor(listener: Listener) = listOf(
        "CONTENT-TYPE: text/xml; charset=\"utf-8\"",
        "NT: upnp:event",
        "NTS: upnp:propchange",
        "SID: ${listener.id}",
        "SEQ: ${listener.count}",
    )

    private fun forgetOld() {
        val now = clock()
        listeners.values.removeAll { it.untilMs <= now }
    }

    companion object {
        private const val TAG = "tv-dlna"
        const val MOST = 16
        const val MOST_FROM_ONE = 4
        private const val MOST_MISSES = 3
        private const val TOGETHER_MS = 200L
        private const val MS_PER_S = 1_000L
        private const val LAST_COUNT = 4_294_967_295L
        private const val SHORTEST_S = 60
        private const val LONGEST_S = 1_800
        private const val HTTP_PORT = 80
        private const val TIMEOUT_MS = 3_000
        private val OK = 200..299

        fun secondsIn(asked: String?): Int =
            asked?.substringAfter('-', "")?.trim()?.toIntOrNull()?.coerceIn(SHORTEST_S, LONGEST_S) ?: LONGEST_S

        fun callbackIn(header: String?, from: String): URI? = header.orEmpty().split('<', '>')
            .mapNotNull { runCatching { URI(it.trim()) }.getOrNull() }
            .firstOrNull { it.scheme.equals("http", ignoreCase = true) && it.host?.trim('[', ']') == from }

        private fun postNotice(to: URI, headers: List<String>, body: ByteArray): Int = Socket().use { socket ->
            val port = to.port.takeIf { it > 0 } ?: HTTP_PORT
            socket.connect(InetSocketAddress(to.host.trim('[', ']'), port), TIMEOUT_MS)
            socket.soTimeout = TIMEOUT_MS
            val path = to.rawPath.orEmpty().ifEmpty { "/" } + to.rawQuery?.let { "?$it" }.orEmpty()
            val head = listOf("NOTIFY $path HTTP/1.1", "HOST: ${to.host}:$port") + headers +
                listOf("CONTENT-LENGTH: ${body.size}", "CONNECTION: close", "", "")
            val out = socket.getOutputStream()
            out.write(head.joinToString("\r\n").toByteArray(Charsets.ISO_8859_1) + body)
            out.flush()
            statusOf(socket)
        }

        private fun statusOf(socket: Socket): Int {
            val said = ByteArray(STATUS_LINE)
            val read = socket.getInputStream().read(said).coerceAtLeast(0)
            val line = String(said, 0, read, Charsets.ISO_8859_1)
            return line.split(' ').getOrNull(1)?.take(STATUS_CHARS)?.toIntOrNull() ?: 0
        }

        private const val STATUS_LINE = 64
        private const val STATUS_CHARS = 3
    }
}
