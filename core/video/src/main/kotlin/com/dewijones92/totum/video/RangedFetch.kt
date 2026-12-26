package com.dewijones92.totum.video

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.downloadFailedBy
import com.dewijones92.totum.domain.DownloadState
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

class RangedFetch(private val client: OkHttpClient, private val chunkBytes: Long = CHUNK_BYTES) {

    /** Null when [into] holds the whole stream, else why not. */
    suspend fun fetch(
        url: HttpUrl,
        into: File,
        goOn: Boolean = false,
        onBytes: suspend (Long) -> Unit,
    ): DownloadState.Failed? {
        val total = lengthOf(url) ?: try {
            askedLength(url)
        } catch (e: IOException) {
            return downloadFailedBy(e, "could not ask the server for the length: $e")
        } ?: return DownloadState.Failed("neither the link nor the server states a length")
        into.parentFile?.mkdirs()
        if (!goOn || into.length() > total) into.delete()
        val failure = try {
            writeAll(url, total, into, onBytes)?.let { DownloadState.Failed(it) }
        } catch (e: IOException) {
            downloadFailedBy(e, "stopped at byte ${into.length()} of $total: $e")
        }
        val got = into.length()
        return failure ?: if (got == total) null else DownloadState.Failed("got $got of $total bytes")
    }

    private suspend fun writeAll(url: HttpUrl, total: Long, into: File, onBytes: suspend (Long) -> Unit): String? =
        FileOutputStream(into, true).use { out ->
            var written = into.length()
            while (written < total) {
                val end = minOf(written + chunkBytes, total) - 1
                copyRange(url, written, end, total, out)?.let { return@use "$it at byte $written of $total" }
                written = into.length()
                onBytes(written)
            }
            null
        }

    private fun askedLength(url: HttpUrl): Long? {
        val request = Request.Builder().url(url.value).header("Range", "bytes=0-0").build()
        return client.newCall(request).execute().use { response ->
            response.header("Content-Range")?.substringAfterLast('/')?.toLongOrNull()
        }
    }

    private fun copyRange(url: HttpUrl, from: Long, to: Long, total: Long, out: OutputStream): String? {
        val request = Request.Builder().url(url.value).header("Range", "bytes=$from-$to").build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return "HTTP ${response.code}"
            response.notTheBytesFrom(from, total)?.let { return it }
            response.body.byteStream().use { it.copyTo(out, BUFFER_BYTES) }
        }
        out.flush()
        return null
    }

    private fun Response.notTheBytesFrom(from: Long, total: Long): String? {
        val stated = STATED_RANGE.find(header("Content-Range").orEmpty())
            ?: return "the server sent the whole file instead of a part of it".takeIf { from > 0 }
        val (start, whole) = stated.destructured
        val same = start.toLongOrNull() == from && (whole == "*" || whole.toLongOrNull() == total)
        return if (same) null else "the server sent \"${stated.value}\", not the bytes from $from of $total"
    }

    companion object {
        private val STATED_RANGE = Regex("""bytes (\d+)-\d+/(\d+|\*)""")
        private const val CHUNK_BYTES = 10L * 1024 * 1024
        private const val BUFFER_BYTES = 64 * 1024

        fun lengthOf(url: HttpUrl): Long? = Regex(
            """[?&]clen=(\d+)"""
        ).find(url.value)?.groupValues?.get(1)?.toLongOrNull()
    }
}
