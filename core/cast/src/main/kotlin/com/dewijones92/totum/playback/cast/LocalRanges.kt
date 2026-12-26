package com.dewijones92.totum.playback.cast

import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.RandomAccessFile

public object LocalRanges {

    public fun bytes(file: File, span: ByteSpan): ByteArray = RandomAccessFile(file, "r").use { f ->
        val last = minOf(span.last, f.length() - 1)
        ByteArray((last - span.first + 1).toInt().coerceAtLeast(0)).also {
            f.seek(span.first)
            f.readFully(it)
        }
    }

    public fun reply(
        file: File,
        range: String?,
        type: String = if (file.extension == "mp4") "video/mp4" else "video/webm",
    ): HttpReply {
        return replyFor(file.length(), range, type) { first, length -> open(file, first, length) }
    }

    internal fun open(file: File, first: Long, length: Long): InputStream =
        Bounded(FileInputStream(file).apply { skip(first) }, length)

    public fun replyFor(
        total: Long,
        range: String?,
        type: String,
        open: (first: Long, length: Long) -> InputStream,
    ): HttpReply = when (val part = Part.of(range, total)) {
        Part.Whole -> HttpReply.Stream(Http.OK, type, total, RANGES) { open(0, total) }
        Part.None -> HttpReply.Bytes(
            Http.RANGE_NOT_SATISFIABLE,
            "text/plain",
            ByteArray(0),
            RANGES + ("Content-Range" to "bytes */$total"),
        )
        is Part.Of -> HttpReply.Stream(
            Http.PARTIAL,
            type,
            part.length,
            RANGES + ("Content-Range" to "bytes ${part.first}-${part.last}/$total"),
        ) { open(part.first, part.length) }
    }

    internal sealed interface Part {
        data object Whole : Part
        data object None : Part
        data class Of(val first: Long, val last: Long) : Part {
            val length: Long get() = last - first + 1
        }

        companion object {
            private val RANGE = Regex("""\s*bytes\s*=\s*(\d*)\s*-\s*(\d*)\s*(,.*)?""", RegexOption.IGNORE_CASE)

            fun of(range: String?, total: Long): Part {
                val asked = range?.let(RANGE::matchEntire) ?: return Whole
                val first = asked.groupValues[1].toLongOrNull()
                val last = asked.groupValues[2].toLongOrNull()
                return when {
                    first == null && last == null -> Whole
                    first == null -> theLast(last ?: 0L, total)
                    last != null && last < first -> Whole
                    first >= total -> None
                    else -> Of(first, minOf(last ?: Long.MAX_VALUE, total - 1))
                }
            }

            private fun theLast(bytes: Long, total: Long): Part =
                if (bytes == 0L || total == 0L) None else Of(maxOf(0L, total - bytes), total - 1)
        }
    }

    private val RANGES = mapOf("Accept-Ranges" to "bytes")

    private class Bounded(private val inner: InputStream, private var left: Long) : InputStream() {
        override fun read(): Int = if (left <= 0) -1 else inner.read().also { if (it >= 0) left-- }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (left <= 0) return -1
            val n = inner.read(b, off, minOf(len.toLong(), left).toInt())
            if (n > 0) left -= n
            return n
        }

        override fun close() = inner.close()
    }
}
