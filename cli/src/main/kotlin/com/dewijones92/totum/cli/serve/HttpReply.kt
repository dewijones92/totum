package com.dewijones92.totum.cli.serve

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

internal fun HttpExchange.queryAll(name: String): List<String> =
    requestURI.rawQuery.orEmpty().split('&').filter { it.startsWith("$name=") }
        .map { URLDecoder.decode(it.removePrefix("$name="), Charsets.UTF_8) }

internal fun HttpExchange.query(name: String): String? = queryAll(name).firstOrNull()

internal interface Routes {
    fun handles(path: String): Boolean
    fun handle(exchange: HttpExchange, method: String, path: String)
}
