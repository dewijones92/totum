package com.dewijones92.totum.data.phone

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.PhoneMediaEntry
import com.dewijones92.totum.domain.PhoneMediaIds
import com.dewijones92.totum.domain.PhoneMediaKind
import com.dewijones92.totum.domain.Picture
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.pictureOfFileName
import com.dewijones92.totum.domain.toPlayableOrNull
import java.security.MessageDigest

public data class PickedFile(
    public val uri: String,
    public val displayName: String?,
    public val mimeType: String?,
    public val sizeBytes: Long?,
)

public enum class PickRefusal {
    NOT_AUDIO_OR_VIDEO,
    NO_FILE_TOTUM_CAN_REACH,
    NOT_ALLOWED_TO_READ,
}

public sealed interface Located {
    public data class InMediaStore(public val row: PhoneMediaRow, public val contentUri: String) : Located
    public data class AtPath(public val path: String) : Located
    public data class Nowhere(public val why: String) : Located
}

public interface PickedFileLocator {
    public suspend fun locate(file: PickedFile, kind: PhoneMediaKind): Located

    public fun canRead(path: String): Boolean

    public fun keepAccess(file: PickedFile): Boolean
}

public object NoPickedFiles : PickedFileLocator {
    override suspend fun locate(file: PickedFile, kind: PhoneMediaKind): Located =
        Located.Nowhere("no file picker here")

    override fun canRead(path: String): Boolean = false

    override fun keepAccess(file: PickedFile): Boolean = false
}

public sealed interface Added {
    public val name: String

    public data class Item(
        override val name: String,
        public val playable: PlayableItem,
        public val path: String,
    ) : Added

    public data class Refused(
        override val name: String,
        public val why: PickRefusal,
        public val detail: String,
    ) : Added
}

public object PickedKinds {
    private val AUDIO_MIMES = setOf("application/ogg")

    public fun of(mimeType: String?, displayName: String?): PhoneMediaKind? {
        val mime = mimeType?.substringBefore(';')?.trim()?.lowercase()
        return when {
            mime == null || mime.isEmpty() || mime == "application/octet-stream" -> byName(displayName)
            mime.startsWith("audio/") || mime in AUDIO_MIMES -> PhoneMediaKind.AUDIO
            mime.startsWith("video/") -> PhoneMediaKind.VIDEO
            else -> null
        }
    }

    private fun byName(displayName: String?): PhoneMediaKind? = when (pictureOfFileName(displayName.orEmpty())) {
        Picture.YES -> PhoneMediaKind.VIDEO
        Picture.NO -> PhoneMediaKind.AUDIO
        Picture.UNKNOWN -> null
    }
}

public object ExternalStorageDocs {
    private const val PRIMARY = "primary"
    private const val PRIMARY_ROOT = "/storage/emulated/0"
    private const val RAW = "raw:"
    private val VOLUME_ID = Regex(
        "[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}|[0-9A-Fa-f]{8}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{4}-[0-9A-Fa-f]{12}",
    )

    public fun pathOf(documentId: String): String? {
        if (documentId.startsWith(RAW)) {
            return documentId.removePrefix(RAW).takeIf { it.startsWith("/storage/") }
                ?.takeUnless { it.hasDotDot() }
        }
        val volume = documentId.substringBefore(':', missingDelimiterValue = "")
        val relative = documentId.substringAfter(':', missingDelimiterValue = "")
        val known = volume == PRIMARY || VOLUME_ID.matches(volume)
        if (relative.isEmpty() || !known || relative.hasDotDot()) return null
        val root = if (volume == PRIMARY) PRIMARY_ROOT else "/storage/$volume"
        return "$root/${relative.trimStart('/')}"
    }

    private fun String.hasDotDot(): Boolean = split('/').any { it == ".." }
}

public object MediaLibraryAddress {
    private const val AUTHORITY = "media"
    private const val BEFORE_ID = 2
    private const val BEFORE_MEDIA = 3
    private val MEDIA_TABLES = setOf("audio", "video")

    public fun idOf(authority: String?, pathSegments: List<String>): Long? {
        if (authority != AUTHORITY) return null
        val atEnd = pathSegments.size
        val inFiles = atEnd >= BEFORE_ID && pathSegments[atEnd - BEFORE_ID] == "file"
        val inMediaTable = atEnd >= BEFORE_MEDIA &&
            pathSegments[atEnd - BEFORE_ID] == "media" && pathSegments[atEnd - BEFORE_MEDIA] in MEDIA_TABLES
        return pathSegments.lastOrNull()?.toLongOrNull()?.takeIf { inFiles || inMediaTable }
    }
}

public class PickedFiles(private val locator: PickedFileLocator) {

    public suspend fun add(files: List<PickedFile>, via: String): List<Added> {
        val seen = mutableSetOf<String>()
        val added = files.mapNotNull { file -> one(file, via)?.takeIf { it.isNew(seen) } }
        val kept = added.count { it is Added.Item }
        Diag.log(
            "phone-media",
            "picked files via $via: ${files.size} given, $kept added, ${added.size - kept} refused",
        )
        return added
    }

    private fun Added.isNew(seen: MutableSet<String>): Boolean {
        if (this !is Added.Item) return true
        val fresh = seen.add(path)
        if (!fresh) Diag.log("phone-media", "picked \"$name\" again in the same pick; counted once ($path)")
        return fresh
    }

    private suspend fun one(file: PickedFile, via: String): Added? {
        val name = file.displayName?.takeIf { it.isNotBlank() } ?: file.uri.substringAfterLast('/')
        val kind = PickedKinds.of(file.mimeType, file.displayName)
            ?: return refused(file, name, PickRefusal.NOT_AUDIO_OR_VIDEO, "mime=${file.mimeType} via=$via")
        val kept = locator.keepAccess(file)
        val entry = when (val located = locator.locate(file, kind)) {
            is Located.InMediaStore -> located.row.toEntry(kind, located.contentUri)
                ?: return refused(file, name, PickRefusal.NO_FILE_TOTUM_CAN_REACH, "the library row has no file path")
            is Located.AtPath -> pathEntry(kind, located.path, file)
            is Located.Nowhere -> return refused(file, name, PickRefusal.NO_FILE_TOTUM_CAN_REACH, located.why)
        }
        if (!locator.canRead(entry.path)) {
            return refused(file, name, PickRefusal.NOT_ALLOWED_TO_READ, "path=${entry.path} access_kept=$kept")
        }
        val playable = entry.toPlayableOrNull()
            ?: return refused(file, name, PickRefusal.NOT_AUDIO_OR_VIDEO, "no playable item for kind=$kind")
        Diag.log(
            "phone-media",
            "picked \"$name\" via=$via kind=$kind path=${entry.path} id=${playable.item.id.value} " +
                "bytes=${file.sizeBytes} access_kept=$kept",
        )
        return Added.Item(name, playable, entry.path)
    }

    private fun refused(file: PickedFile, name: String, why: PickRefusal, detail: String): Added.Refused {
        Diag.warn("phone-media", "picked \"$name\" refused: $why ($detail) uri_authority=${authorityOf(file.uri)}")
        return Added.Refused(name, why, detail)
    }

    private fun authorityOf(uri: String): String = uri.substringAfter("://", "").substringBefore('/')

    private fun pathEntry(kind: PhoneMediaKind, path: String, file: PickedFile): PhoneMediaEntry {
        val name = file.displayName?.takeIf { it.isNotBlank() } ?: path.substringAfterLast('/')
        return PhoneMediaEntry(
            kind = kind,
            key = PhoneMediaIds.keyOf(PATH_REF + digestOf(path), path),
            title = name.substringBeforeLast('.', name),
            path = path,
            uri = file.uri,
            mimeType = file.mimeType,
            sizeBytes = file.sizeBytes,
            folder = path.substringBeforeLast('/', "").substringAfterLast('/').takeIf { it.isNotBlank() },
        )
    }

    private fun digestOf(path: String): String =
        MessageDigest.getInstance("SHA-256").digest(path.toByteArray(Charsets.UTF_8))
            .take(REF_BYTES).joinToString("") { "%02x".format(it) }

    private companion object {
        const val PATH_REF = "f-"
        const val REF_BYTES = 6
    }
}
