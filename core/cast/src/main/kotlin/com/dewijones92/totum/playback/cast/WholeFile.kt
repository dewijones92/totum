package com.dewijones92.totum.playback.cast

import java.io.BufferedInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream

internal interface WholeFile {
    val bytes: Long
    val saidType: String?
    fun read(span: ByteSpan): ByteArray
    fun from(first: Long, length: Long): InputStream

    companion object {
        fun at(address: String, upstream: (String, String?) -> UpstreamReply): WholeFile? =
            if (address.startsWith("http")) OnTheWeb.at(address, upstream) else OnDisk.at(address)
    }
}

private class OnDisk(private val file: File) : WholeFile {
    override val bytes = file.length()
    override val saidType: String? = null

    override fun read(span: ByteSpan): ByteArray = LocalRanges.bytes(file, span)

    override fun from(first: Long, length: Long): InputStream {
        val now = file.length()
        if (now != bytes) throw IOException("the file is $now bytes now, and was $bytes when it was given")
        return LocalRanges.open(file, first, length)
    }

    companion object {
        fun at(address: String): OnDisk? =
            File(CastStreamServer.pathOf(address)).takeIf { it.length() > 0 }?.let(::OnDisk)
    }
}

private class OnTheWeb(
    private val url: String,
    override val bytes: Long,
    override val saidType: String?,
    private val head: ByteArray,
    private val upstream: (String, String?) -> UpstreamReply,
) : WholeFile {

    override fun read(span: ByteSpan): ByteArray {
        val last = minOf(span.last, bytes - 1)
        if (last < head.size) return head.copyOfRange(minOf(span.first, last + 1).toInt(), last.toInt() + 1)
        return ChunkedUpstream(url, span.first, last - span.first + 1, get = upstream).use { it.readBytes() }
    }

    override fun from(first: Long, length: Long): InputStream {
        val each = if (isYouTubes(url)) ChunkedUpstream.DEFAULT_CHUNK_BYTES else AT_A_TIME
        val body = BufferedInputStream(ChunkedUpstream(url, first, length, each, upstream))
        body.mark(1)
        body.read()
        body.reset()
        return body
    }

    companion object {
        private const val AT_A_TIME = 32L * 1024 * 1024

        fun at(url: String, upstream: (String, String?) -> UpstreamReply): OnTheWeb? {
            val reply = upstream(url, "bytes=0-")
            return reply.body().use { body ->
                val total = reply.totalLength ?: reply.contentLength ?: 0
                if (reply.status != Http.PARTIAL || total <= 0) {
                    null
                } else {
                    val head = ByteArray(minOf(total, StreamLayouts.HEAD_BYTES).toInt())
                    OnTheWeb(url, total, reply.contentType.substringBefore(';').trim(), body.fill(head), upstream)
                }
            }
        }

        private fun InputStream.fill(into: ByteArray): ByteArray {
            var have = 0
            while (have < into.size) {
                val got = read(into, have, into.size - have)
                if (got < 0) throw IOException("the source ended after $have of its first ${into.size} bytes")
                have += got
            }
            return into
        }
    }
}

internal fun isYouTubes(address: String): Boolean = address.contains("googlevideo.com")
