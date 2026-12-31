package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicLong

public class HttpRequest(
    public val method: String,
    public val path: String,
    public val headers: Map<String, String>,
    public val from: String,
    public val body: ByteArray? = null,
) {
    public fun header(name: String): String? = headers[name.lowercase()]
}

internal fun replyStatus(reply: HttpReply): Int = when (reply) {
    is HttpReply.Bytes -> reply.status
    is HttpReply.Stream -> reply.status
}

public sealed interface HttpReply {
    public data class Bytes(
        val status: Int,
        val type: String,
        val body: ByteArray,
        val extra: Map<String, String> = emptyMap()
    ) : HttpReply

    public class Stream(
        public val status: Int,
        public val type: String,
        public val length: Long?,
        public val extra: Map<String, String>,
        public val open: () -> InputStream,
    ) : HttpReply
}

public interface HttpDoor {
    public fun enter(from: java.net.InetAddress): Boolean

    public fun left()
}

public class CastHttpServer(
    private val handle: (HttpRequest) -> HttpReply,
    private val address: java.net.InetAddress? = null,
    /** Paths only a page served from here may read. Every other reply may be read from any origin: a TV needs that. */
    private val ownPageOnly: (HttpRequest) -> Boolean = { false },
    private val door: HttpDoor? = null,
    private val mostBody: Int = 0,
    private val pool: ExecutorService = Executors.newCachedThreadPool { work ->
        Thread(work, "cast-http").apply { isDaemon = true }
    },
) {

    private var socket: ServerSocket? = null
    private val served = AtomicLong()
    private val requests = AtomicLong()

    @get:Synchronized
    public val port: Int get() = socket?.localPort ?: -1

    @Synchronized
    public fun start(preferredPort: Int): Int {
        socket?.let { return it.localPort }
        val s = runCatching {
            ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(address, preferredPort))
            }
        }
            .getOrElse {
                val fallback = ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(address, 0))
                }
                Diag.warn(
                    "cast",
                    "dewidebug port $preferredPort is taken (${it.message}); " +
                        "serving on ${fallback.localPort} instead, so any address built for port " +
                        "$preferredPort reaches whoever holds it, not this server",
                    it,
                )
                fallback
            }
        socket = s
        Thread({ accept(s) }, "cast-http-accept").apply { isDaemon = true }.start()
        Diag.log("cast", "server listening on port ${s.localPort}")
        return s.localPort
    }

    @Synchronized
    public fun stop() {
        socket?.let {
            runCatching { it.close() }
            Diag.log("cast", "server stopped after ${requests.get()} requests, ${served.get() / Http.KB}KB served")
        }
        socket = null
    }

    private fun accept(s: ServerSocket) {
        while (!s.isClosed) {
            val client = try {
                s.accept()
            } catch (e: SocketException) {
                Diag.log("cast", "server socket closed: ${e.message}")
                return
            }
            if (s.isClosed) {
                runCatching { client.close() }
            } else if (door?.enter(client.inetAddress) == false) {
                runCatching { client.close() }
            } else {
                handOver(client)
            }
        }
    }

    private fun handOver(client: Socket) {
        try {
            pool.execute { serveAndLeave(client) }
        } catch (e: RejectedExecutionException) {
            Diag.warn("cast", "dewidebug nobody is left to answer ${client.inetAddress.hostAddress}", e)
            door?.left()
            runCatching { client.close() }
        }
    }

    private fun serveAndLeave(client: Socket) = try {
        serve(client)
    } finally {
        door?.left()
    }

    private fun serve(client: Socket) {
        client.use { c ->
            c.soTimeout = READ_TIMEOUT_MS
            val input = BufferedInputStream(c.getInputStream())
            val output = c.getOutputStream()
            try {
                val request = read(input, c.inetAddress.hostAddress ?: "?") ?: return
                requests.incrementAndGet()
                val reply = if (request.method == "OPTIONS") {
                    HttpReply.Bytes(Http.NO_CONTENT, "text/plain", ByteArray(0))
                } else {
                    runCatching { handle(request) }.getOrElse {
                        Diag.warn("cast", "request ${request.method} ${request.path} failed", it)
                        HttpReply.Bytes(Http.BAD_GATEWAY, "text/plain", (it.message ?: "failed").toByteArray())
                    }
                }
                write(request, reply, output)
            } catch (e: SocketException) {
                Diag.log("cast", "client ${c.inetAddress.hostAddress} went away: ${e.message}")
            } catch (e: java.io.IOException) {
                Diag.log("cast", "client ${c.inetAddress.hostAddress} connection ended: ${e.message}")
            }
        }
    }

    private fun read(input: InputStream, from: String): HttpRequest? {
        val line = readLine(input) ?: return null
        val parts = line.split(' ')
        if (parts.size < 2) return null
        val headers = generateSequence { readLine(input) }
            .takeWhile { it.isNotEmpty() }
            .take(MAX_HEADERS)
            .filter { it.indexOf(':') > 0 }
            .associate { it.substringBefore(':').trim().lowercase() to it.substringAfter(':').trim() }
        return HttpRequest(parts[0], parts[1], headers, from, body(input, headers))
    }

    private fun body(input: InputStream, headers: Map<String, String>): ByteArray? {
        val length = headers["content-length"]?.toIntOrNull()?.takeIf { it in 1..mostBody } ?: return null
        return ByteArray(length).also { DataInputStream(input).readFully(it) }
    }

    private fun readLine(input: InputStream): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b < 0) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(b.toChar())
            if (sb.length > MAX_LINE) return null
        }
    }

    private fun write(request: HttpRequest, reply: HttpReply, out: OutputStream) {
        val head = StringBuilder()
        fun headers(status: Int, type: String, length: Long?, extra: Map<String, String>) {
            head.append("HTTP/1.1 $status ${reason(status)}\r\n")
            head.append("Content-Type: $type\r\n")
            length?.let { head.append("Content-Length: $it\r\n") }
            if (!ownPageOnly(request)) head.append(ANY_ORIGIN)
            head.append("Cache-Control: no-store\r\nConnection: close\r\n")
            extra.forEach { (k, v) -> head.append("$k: $v\r\n") }
            head.append("\r\n")
            out.write(head.toString().toByteArray(Charsets.ISO_8859_1))
        }
        when (reply) {
            is HttpReply.Bytes -> {
                headers(reply.status, reply.type, reply.body.size.toLong(), reply.extra)
                if (request.method != "HEAD") out.write(reply.body)
                served.addAndGet(reply.body.size.toLong())
            }
            is HttpReply.Stream -> {
                headers(reply.status, reply.type, reply.length, reply.extra)
                if (request.method != "HEAD") reply.open().use { served.addAndGet(it.copyTo(out, COPY_BUFFER)) }
            }
        }
        out.flush()
    }

    private fun reason(status: Int) = when (status) {
        Http.OK -> "OK"
        Http.NO_CONTENT -> "No Content"
        Http.PARTIAL -> "Partial Content"
        Http.NOT_FOUND -> "Not Found"
        Http.RANGE_NOT_SATISFIABLE -> "Range Not Satisfiable"
        else -> "Error"
    }

    private companion object {
        const val READ_TIMEOUT_MS = 30_000
        const val MAX_LINE = 16 * 1024
        const val MAX_HEADERS = 100
        const val COPY_BUFFER = 64 * 1024
        const val ANY_ORIGIN = "Access-Control-Allow-Origin: *\r\n" +
            "Access-Control-Allow-Headers: *\r\n" +
            "Access-Control-Allow-Methods: GET, HEAD, OPTIONS\r\n" +
            "Access-Control-Expose-Headers: Content-Range, Content-Length, Accept-Ranges\r\n"
    }
}

public object Http {
    public const val OK: Int = 200
    internal const val NO_CONTENT: Int = 204
    public const val PARTIAL: Int = 206
    internal const val CLIENT_ERROR: Int = 400
    internal const val UNAUTHORIZED: Int = 401
    public const val FORBIDDEN: Int = 403
    internal const val CONFLICT: Int = 409
    internal const val LENGTH_REQUIRED: Int = 411
    internal const val PRECONDITION_FAILED: Int = 412
    internal const val TOO_LARGE: Int = 413
    internal const val SERVER_ERROR: Int = 500
    internal const val UNAVAILABLE: Int = 503
    public const val NOT_FOUND: Int = 404
    public const val RANGE_NOT_SATISFIABLE: Int = 416
    internal const val BAD_GATEWAY: Int = 502
    public const val KB: Long = 1024
    public const val MILLIS: Long = 1000
    public const val MPD: String = "application/dash+xml"
    public const val HLS_PLAYLIST: String = "application/x-mpegURL"
}
