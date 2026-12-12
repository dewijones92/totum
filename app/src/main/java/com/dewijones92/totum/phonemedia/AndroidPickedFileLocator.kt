package com.dewijones92.totum.phonemedia

import android.content.ContentResolver
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.net.toUri
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.phone.ExternalStorageDocs
import com.dewijones92.totum.data.phone.Located
import com.dewijones92.totum.data.phone.MediaLibraryAddress
import com.dewijones92.totum.data.phone.MediaStoreColumns
import com.dewijones92.totum.data.phone.PhoneMediaRow
import com.dewijones92.totum.data.phone.PickedFile
import com.dewijones92.totum.data.phone.PickedFileLocator
import com.dewijones92.totum.domain.PhoneMediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class AndroidPickedFileLocator(private val context: Context) : PickedFileLocator {

    private val resolver: ContentResolver = context.contentResolver

    override suspend fun locate(file: PickedFile, kind: PhoneMediaKind): Located = withContext(Dispatchers.IO) {
        val uri = file.uri.toUri()
        val byId = mediaIdOf(uri)?.let { id -> rowWhere(kind, "${MediaStoreColumns.ID} = ?", id.toString()) }
        val path = if (byId == null) documentPath(uri) else null
        val byPath = path?.let { rowWhere(kind, "${MediaStoreColumns.DATA} = ?", it) }
        val found = byId ?: byPath
        when {
            found != null -> inLibrary(kind, found, if (byId != null) "media id" else "document path")
            path != null -> Located.AtPath(
                path
            ).also { Diag.log(TAG, "${authority(uri)}: a storage path, not in the library") }
            else -> byNameAndSize(file, kind)
                ?: Located.Nowhere("authority=${authority(uri)}: not in the media library and not a plain storage file")
        }
    }

    override fun canRead(path: String): Boolean = File(path).let { it.isFile && it.canRead() }

    override fun keepAccess(file: PickedFile): Boolean {
        val uri = file.uri.toUri()
        return runCatching {
            resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            true
        }.getOrElse { failure ->
            Diag.log(
                TAG,
                "${authority(uri)}: read access cannot be kept past this pick (${failure.javaClass.simpleName})"
            )
            false
        }
    }

    private fun mediaIdOf(uri: Uri): Long? {
        val media = when {
            uri.authority == MEDIA_AUTHORITY -> uri
            DocumentsContract.isDocumentUri(context, uri) ->
                runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull()
            else -> null
        }
        val id = media?.let { MediaLibraryAddress.idOf(it.authority, it.pathSegments) }
        if (media != null && id == null) {
            Diag.log(TAG, "${authority(media)}: not a media library item address, so its last number is not an id")
        }
        return id
    }

    private fun documentPath(uri: Uri): String? {
        if (!DocumentsContract.isDocumentUri(context, uri)) return null
        if (uri.authority !in STORAGE_DOCUMENT_AUTHORITIES) return null
        return runCatching { DocumentsContract.getDocumentId(uri) }.getOrNull()?.let(ExternalStorageDocs::pathOf)
    }

    private fun byNameAndSize(file: PickedFile, kind: PhoneMediaKind): Located? {
        val name = file.displayName?.takeIf { it.isNotBlank() }
        val size = file.sizeBytes
        if (name == null || size == null) return null
        val rows =
            rowsWhere(
                kind,
                "${MediaStoreColumns.DISPLAY_NAME} = ? AND ${MediaStoreColumns.SIZE} = ?",
                name,
                size.toString()
            )
        return when (rows.size) {
            0 -> null
            1 -> inLibrary(kind, rows.single(), "name and size")
            else -> Located.Nowhere(
                "${rows.size} files in the media library share that name and size, so none was chosen"
            )
        }
    }

    private fun inLibrary(kind: PhoneMediaKind, row: PhoneMediaRow, how: String): Located {
        Diag.log(TAG, "resolved a picked file through its $how to library row ${row.id}")
        return Located.InMediaStore(
            row,
            ContentUris.withAppendedId(MediaStorePhoneSource.collectionOf(kind), row.id).toString()
        )
    }

    private fun rowWhere(kind: PhoneMediaKind, selection: String, vararg args: String): PhoneMediaRow? =
        rowsWhere(kind, selection, *args).firstOrNull()

    private fun rowsWhere(kind: PhoneMediaKind, selection: String, vararg args: String): List<PhoneMediaRow> {
        val query = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
            putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, arrayOf(*args))
            putInt(ContentResolver.QUERY_ARG_LIMIT, MATCHES_LOOKED_AT)
        }
        val rows = mutableListOf<PhoneMediaRow>()
        runCatching {
            resolver.query(
                MediaStorePhoneSource.collectionOf(kind),
                MediaStoreColumns.projection(kind).toTypedArray(),
                query,
                null,
            )?.use { cursor -> while (cursor.moveToNext()) rows += cursor.toRow() }
        }.onFailure { Diag.warn(TAG, "the media library could not be asked about a picked file ($selection)", it) }
        return rows
    }

    private fun authority(uri: Uri): String = uri.authority ?: uri.scheme ?: "unknown"

    private companion object {
        const val TAG = "phone-media"
        const val MATCHES_LOOKED_AT = 3
        const val MEDIA_AUTHORITY = MediaStore.AUTHORITY
        val STORAGE_DOCUMENT_AUTHORITIES = setOf(
            "com.android.externalstorage.documents",
            "com.android.providers.downloads.documents",
        )
    }
}
