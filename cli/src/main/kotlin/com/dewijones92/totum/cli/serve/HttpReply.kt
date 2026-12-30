package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.playback.cast.HttpReply
import com.sun.net.httpserver.HttpExchange
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import java.net.URLDecoder
import java.util.zip.Deflater
import java.util.zip.GZIPOutputStream

internal class ReplySizes(val plain: Long, val sent: Long)

internal fun HttpExchange.reply(code: Int, body: String) {
    replySized(code, body)
}

internal fun HttpExchange.replySized(code: Int, body: String): ReplySizes {
    val plain = body.toByteArray()
    val large = plain.size >= COMPRESS_FROM_BYTES
    val compressed = large && acceptsGzip()
    responseHeaders.add("Content-Type", "application/json")
    if (large) responseHeaders.add("Vary", "Accept-Encoding")
    if (compressed) responseHeaders.add("Content-Encoding", "gzip")
    val bytes = if (compressed) plain.gzippedFast() else plain
    sendResponseHeaders(code, bytes.size.toLong())
    responseBody.use { it.write(bytes) }
    return ReplySizes(plain.size.toLong(), bytes.size.toLong())
}

private fun HttpExchange.acceptsGzip(): Boolean = requestHeaders["Accept-Encoding"].orEmpty()
    .flatMap { it.split(',') }
    .map { it.filterNot(Char::isWhitespace).lowercase() }
    .any { it == "gzip" || it.startsWith("gzip;") && it.substringAfter("q=", "1").toDoubleOrNull() != 0.0 }

private fun ByteArray.gzippedFast(): ByteArray {
    val out = ByteArrayOutputStream(size / EXPECTED_SHRINK)
    FastGzip(out).use { it.write(this) }
    return out.toByteArray()
}

private class FastGzip(out: OutputStream) : GZIPOutputStream(out) {
    init {
        def.setLevel(Deflater.BEST_SPEED)
    }
}

internal const val COMPRESS_FROM_BYTES = 8 * 1024

private const val EXPECTED_SHRINK = 4

/** Sends on what the cast server answered. A known length is always said, so a stream cut short is seen to be. */
internal fun HttpExchange.answer(reply: HttpReply) {
    val length = when (reply) {
        is HttpReply.Bytes -> reply.body.size.toLong()
        is HttpReply.Stream -> reply.length
    }
    val (status, type, extra) = when (reply) {
        is HttpReply.Bytes -> Triple(reply.status, reply.type, reply.extra)
        is HttpReply.Stream -> Triple(reply.status, reply.type, reply.extra)
    }
    responseHeaders.add("Content-Type", type)
    extra.forEach { (name, value) -> responseHeaders.set(name, value) }
    val onlyTheHead = requestMethod == "HEAD"
    if (onlyTheHead || length == 0L) {
        if (onlyTheHead && length != null) responseHeaders.set("Content-Length", "$length")
        return sendResponseHeaders(status, NO_BODY)
    }
    sendResponseHeaders(status, length ?: IN_CHUNKS)
    when (reply) {
        is HttpReply.Bytes -> responseBody.write(reply.body)
        is HttpReply.Stream -> reply.open().use { it.copyTo(responseBody, COPY_BYTES) }
    }
    responseBody.close()
}

private const val NO_BODY = -1L
private const val IN_CHUNKS = 0L
private const val COPY_BYTES = 64 * 1024

internal fun HttpExchange.queryAll(name: String): List<String> =
    requestURI.rawQuery.orEmpty().split('&').filter { it.startsWith("$name=") }
        .map { URLDecoder.decode(it.removePrefix("$name="), Charsets.UTF_8) }

internal fun HttpExchange.query(name: String): String? = queryAll(name).firstOrNull()

internal interface Routes {
    fun handles(path: String): Boolean
    fun handle(exchange: HttpExchange, method: String, path: String)
}
