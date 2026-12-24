package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import okhttp3.Response
import java.io.File
import java.io.IOException

internal data class PartOrigin(val validator: String?, val total: Long?) {

    fun disagreesWith(response: Response, range: ContentRange): String? {
        val now = response.validatorLike(validator)
        val nowTotal = range.total ?: response.wholeLength(range.from)
        return when {
            total != null && nowTotal != null && total != nowTotal -> "it was $total bytes and is now $nowTotal"
            validator != null && now != null && validator != now -> "its version was $validator and is now $now"
            else -> null
        }
    }

    fun saveBeside(partial: File) {
        try {
            partial.originFile().writeText("${total ?: ""}\n${validator.orEmpty()}")
        } catch (e: IOException) {
            Diag.warn("download", "dewidebug ${partial.name}: could not note which file it came from", e)
        }
    }

    companion object {
        fun of(response: Response, from: Long): PartOrigin = PartOrigin(
            validator = response.strongETag() ?: response.header("Last-Modified")?.takeIf { it.isNotBlank() },
            total = ContentRange.of(response)?.total ?: response.wholeLength(from),
        )

        fun beside(partial: File): PartOrigin? {
            val file = partial.originFile()
            if (!file.exists()) return null
            val lines = try {
                file.readLines()
            } catch (e: IOException) {
                Diag.warn("download", "dewidebug ${partial.name}: could not read which file it came from", e)
                return null
            }
            return PartOrigin(
                validator = lines.getOrNull(1)?.takeIf { it.isNotBlank() },
                total = lines.firstOrNull()?.toLongOrNull(),
            )
        }
    }
}

internal data class ContentRange(val from: Long, val total: Long?) {
    companion object {
        private val SHAPE = Regex("""bytes\s+(\d+)-\d+/(\d+|\*)""", RegexOption.IGNORE_CASE)

        fun of(response: Response): ContentRange? {
            val (from, total) = SHAPE.matchEntire(response.header("Content-Range").orEmpty().trim())
                ?.destructured ?: return null
            return from.toLongOrNull()?.let { ContentRange(it, total.toLongOrNull()) }
        }
    }
}

internal class HeldPart(target: File) {
    val file: File = target.partialDownload()
    val bytes: Long = file.length()
    val origin: PartOrigin? = if (bytes > 0) PartOrigin.beside(file) else null
}

private const val STRONG_ETAG_STARTS_WITH = "\""

private fun Response.strongETag(): String? = header("ETag")?.takeIf { it.startsWith(STRONG_ETAG_STARTS_WITH) }

private fun Response.validatorLike(held: String?): String? =
    if (held?.startsWith(STRONG_ETAG_STARTS_WITH) == true) strongETag() else header("Last-Modified")

private fun Response.wholeLength(from: Long): Long? = body.contentLength().takeIf { it > 0 }?.plus(from)
