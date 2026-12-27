package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.Diag
import java.io.File
import java.io.IOException

private const val PICTURES_KEPT = 16
private const val MEDIA_KEPT = 512

internal enum class Sharing(val stem: String, val keeps: Int) {
    PICTURE("picture", PICTURES_KEPT),
    MEDIA("media", MEDIA_KEPT),
}

internal class SharedFiles(
    private val sharesFrom: List<File> = emptyList(),
    private val now: () -> Long = System::currentTimeMillis,
) {
    private class Shared(
        val file: File,
        val type: String,
        val sharing: Sharing,
        val sameFile: String,
        @Volatile var usedAtMs: Long,
    )

    private val shared = LinkedHashMap<String, Shared>()

    @Volatile
    var lastUsedAtMs: Long = 0L
        private set

    @Synchronized
    fun open(asked: File, base: String, token: String, sharing: Sharing): String? {
        val file = inASharedFolder(asked, sharing) ?: return null
        val type = typeOf(file, sharing)
        if (type == null) {
            Diag.warn(
                "cast",
                "dewidebug ${sharing.stem} ${file.name}: not a kind of ${sharing.stem} this phone shares " +
                    "(.${file.extension}); not shared",
            )
            return null
        }
        if (!file.isFile) {
            Diag.warn("cast", "dewidebug ${sharing.stem} ${file.name}: no such file on this phone; not shared")
            return null
        }
        val at = now()
        dropExpired(at)
        val sameFile = "${sharing.stem}|${file.absolutePath}|${file.length()}|${file.lastModified()}"
        val reused = shared.entries.firstOrNull { it.value.sameFile == sameFile }
        val key = reused?.key ?: token
        if (reused != null) {
            reused.value.usedAtMs = at
        } else {
            shared[key] = Shared(file, type, sharing, sameFile, at)
            evictBeyondLimit(sharing)
        }
        lastUsedAtMs = at
        Diag.log(
            "cast",
            "dewidebug ${sharing.stem} ${file.name} ($type, ${file.length()} bytes) " +
                "${if (reused != null) "already shared as" else "shared as"} ${key.take(TOKEN_LOGGED)}...; " +
                "${shared.size} held [${count(sharing)} ${sharing.stem}, keeps ${sharing.keeps}, " +
                "a link lasts ${LINK_LIFETIME_MS / MINUTE_MS} min after its last use]",
        )
        return "$base/p/$key/${sharing.stem}${suffixOf(file)}"
    }

    @Synchronized
    fun replyTo(request: HttpRequest): HttpReply? {
        val parts = request.path.substringBefore('?').trim('/').split('/')
        if (parts.firstOrNull() != "p") return null
        val token = parts.getOrNull(1).orEmpty()
        val at = now()
        val found = shared[token]
        if (found == null || at - found.usedAtMs > LINK_LIFETIME_MS) {
            val why = if (found == null) "no such file shared" else "its link expired"
            found?.let { shared.remove(token) }
            Diag.warn(
                "cast",
                "dewidebug ${request.from} ${request.method} /p/${token.take(TOKEN_LOGGED)}...: $why",
            )
            return HttpReply.Bytes(Http.NOT_FOUND, "text/plain", "no such file".toByteArray())
        }
        found.usedAtMs = at
        lastUsedAtMs = at
        Diag.log(
            "cast",
            "dewidebug ${request.from} ${request.method} ${found.sharing.stem} ${found.file.name} " +
                "(/p/${token.take(TOKEN_LOGGED)}...) range=${request.header("range")}",
        )
        return LocalRanges.reply(found.file, request.header("range"), found.type)
    }

    @Synchronized
    fun held(): Int = shared.size

    @Synchronized
    fun clear() {
        shared.clear()
    }

    private fun inASharedFolder(asked: File, sharing: Sharing): File? = try {
        val file = asked.canonicalFile
        file.takeIf { sharesFrom.any { folder -> file.startsWith(folder.canonicalFile) } }.also { found ->
            if (found == null) {
                Diag.warn(
                    "cast",
                    "dewidebug ${sharing.stem} ${asked.name}: not in a folder this phone shares from; not shared",
                )
            }
        }
    } catch (failure: IOException) {
        Diag.warn("cast", "dewidebug ${sharing.stem} ${asked.name}: its place could not be read; not shared", failure)
        null
    }

    private fun count(sharing: Sharing) = shared.values.count { it.sharing == sharing }

    private fun dropExpired(at: Long) {
        val before = shared.size
        shared.values.removeAll { at - it.usedAtMs > LINK_LIFETIME_MS }
        if (shared.size != before) {
            Diag.log("cast", "dewidebug ${before - shared.size} shared link(s) expired and were dropped")
        }
    }

    private fun evictBeyondLimit(sharing: Sharing) {
        while (count(sharing) > sharing.keeps) {
            val oldest = shared.entries.filter { it.value.sharing == sharing }.minByOrNull { it.value.usedAtMs }
                ?: return
            shared.remove(oldest.key)
            Diag.warn(
                "cast",
                "dewidebug ${sharing.stem} ${oldest.value.file.name}: the oldest of more than ${sharing.keeps} " +
                    "shared, so its link was dropped",
            )
        }
    }

    companion object {
        const val LINK_LIFETIME_MS = 6 * 60 * 60 * 1000L
        private const val MINUTE_MS = 60_000L
        private const val TOKEN_LOGGED = 6

        private val PICTURES = mapOf(
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "png" to "image/png",
            "webp" to "image/webp",
            "gif" to "image/gif",
        )

        private val MEDIA = mapOf(
            "mp4" to "video/mp4",
            "m4v" to "video/mp4",
            "mp4v" to "video/mp4",
            "f4v" to "video/mp4",
            "mov" to "video/quicktime",
            "qt" to "video/quicktime",
            "mkv" to "video/x-matroska",
            "webm" to "video/webm",
            "3gp" to "video/3gpp",
            "3gpp" to "video/3gpp",
            "3g2" to "video/3gpp2",
            "3gp2" to "video/3gpp2",
            "3gpp2" to "video/3gpp2",
            "avi" to "video/x-msvideo",
            "ts" to "video/mp2t",
            "mts" to "video/mp2t",
            "m2ts" to "video/mp2t",
            "m2t" to "video/mp2t",
            "mpg" to "video/mpeg",
            "mpeg" to "video/mpeg",
            "mpe" to "video/mpeg",
            "m2v" to "video/mpeg",
            "wmv" to "video/x-ms-wmv",
            "asf" to "video/x-ms-asf",
            "flv" to "video/x-flv",
            "ogv" to "video/ogg",
            "mp3" to "audio/mpeg",
            "mpga" to "audio/mpeg",
            "mpa" to "audio/mpeg",
            "mp2" to "audio/mpeg",
            "mp1" to "audio/mpeg",
            "m4a" to "audio/mp4",
            "m4b" to "audio/mp4",
            "m4r" to "audio/mp4",
            "f4a" to "audio/mp4",
            "aac" to "audio/aac",
            "adts" to "audio/aac",
            "ac3" to "audio/ac3",
            "a52" to "audio/ac3",
            "ec3" to "audio/eac3",
            "eac3" to "audio/eac3",
            "ogg" to "audio/ogg",
            "oga" to "audio/ogg",
            "opus" to "audio/ogg",
            "spx" to "audio/ogg",
            "flac" to "audio/flac",
            "wav" to "audio/wav",
            "amr" to "audio/amr",
            "awb" to "audio/amr-wb",
            "3ga" to "audio/3gpp",
            "mka" to "audio/x-matroska",
            "wma" to "audio/x-ms-wma",
            "aif" to "audio/aiff",
            "aiff" to "audio/aiff",
        ) + PICTURES

        fun typeOf(file: File, sharing: Sharing = Sharing.PICTURE): String? = when (sharing) {
            Sharing.PICTURE -> PICTURES[file.extension.lowercase()]
            Sharing.MEDIA -> MEDIA[file.extension.lowercase()]
        }

        fun endingOf(type: String): String? = MEDIA.entries.firstOrNull { it.value == type }?.key

        private fun suffixOf(file: File): String =
            file.extension.lowercase().takeIf { it.isNotEmpty() && it.all(Char::isLetterOrDigit) }
                ?.let { ".$it" }.orEmpty()
    }
}
