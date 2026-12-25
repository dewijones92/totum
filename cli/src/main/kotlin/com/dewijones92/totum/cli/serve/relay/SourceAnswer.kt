package com.dewijones92.totum.cli.serve.relay

import okhttp3.Response
import java.io.IOException
import java.io.InputStream

internal class SourceAnswer(private val response: Response) {
    private val range = response.header("Content-Range")?.let(CONTENT_RANGE::matchEntire)?.groupValues

    class Part(val first: Long, val length: Long, val total: Long)

    val status: Int = response.code
    val type: String = response.header("Content-Type") ?: "application/octet-stream"
    val length: Long? = response.header("Content-Length")?.toLongOrNull()
    val first: Long? = if (status == PARTIAL) range?.get(1)?.toLongOrNull() else 0L
    val total: Long? = if (status == PARTIAL) range?.get(2)?.toLongOrNull() else length
    val part: Part? = first?.let { from -> length?.let { long -> total?.let { all -> Part(from, long, all) } } }

    /** What says that two answers are parts of one file: its tag, weak or strong, or else its date. */
    private val mark: String? = response.header("ETag") ?: response.header("Last-Modified")

    val passedOn: Map<String, String> = listOf("Accept-Ranges", "Content-Range")
        .mapNotNull { name -> response.header(name)?.let { name to it } }.toMap()

    val body: InputStream get() = response.body.byteStream()

    fun close() = response.close()

    fun whyNotRelayed(): String? = when {
        status != OK && status != PARTIAL -> "the source answered $status"
        length == null -> "the source states no length"
        first == null || total == null -> "the source does not say which part of how much it sent"
        response.header("Content-Encoding").orEmpty().lowercase() !in listOf("", "identity") ->
            "the answer is compressed, so its length is not the sound's"
        response.header("icy-metaint") != null -> "it is a radio stream with titles between the sound"
        PLAYLIST_TYPES.any { it in type.lowercase() } -> "it is a playlist, not a sound"
        else -> null
    }

    fun whyNotTheRestOf(before: SourceAnswer, from: Long): IOException? = refusalIn(status) ?: when {
        status >= SERVER_ERROR -> IOException("the source answered $status")
        status != PARTIAL -> CannotJoin("it answered $status and not a part, so it starts from the beginning again")
        first != from -> CannotJoin("it sent another part than the one asked for")
        total != before.total -> CannotJoin("it says $total bytes in all and said ${before.total} before")
        whyNotRelayed() != null -> CannotJoin("${whyNotRelayed()}")
        before.mark == null -> CannotJoin("it gives neither a tag nor a date, so nothing shows it is the same file")
        mark != before.mark -> CannotJoin("its tag or date is not the one it gave before")
        else -> null
    }

    companion object {
        const val NO_SUCH_RANGE = 416
        private val REFUSALS = 400..499
        private const val OK = 200
        private const val PARTIAL = 206
        private const val SERVER_ERROR = 500
        private val CONTENT_RANGE = Regex("""bytes (\d+)-\d+/(\d+)""")
        private val PLAYLIST_TYPES = listOf("mpegurl", "scpls", "dash+xml", "xspf", "text/")

        /** A 416 is about the bytes that were asked for, not about the sound, so it is no refusal of the sound. */
        fun refusalIn(status: Int): IOException? = when (status) {
            NO_SUCH_RANGE -> CannotJoin("it says that the file ends before that byte")
            in REFUSALS -> SourceRefused(status)
            else -> null
        }
    }
}
