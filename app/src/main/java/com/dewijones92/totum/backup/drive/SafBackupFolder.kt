package com.dewijones92.totum.backup.drive

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream

class SafTreeFolder(
    private val resolver: ContentResolver,
    private val tree: Uri,
    place: BackupPlace,
) : BackupFolder {
    override val where: String = place.words
    override val logged: String = place.logged
    private val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))

    private suspend fun listing(): SafListing {
        var listing = queried()
        var asked = 1
        while (listing.stillLoading && listing.error == null && asked < LISTING_TRIES) {
            delay(LISTING_WAIT_MS)
            listing = queried()
            asked++
        }
        listing.incomplete?.let {
            Diag.warn("backup", "$logged listed ${listing.rows.size} file(s) after $asked ask(s), not all: $it")
        }
        return listing
    }

    private fun queried(): SafListing {
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val columns = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        return resolver.query(uri, columns, null, null, null)?.use { cursor ->
            val rows = buildList {
                while (cursor.moveToNext()) {
                    add(SafRow(cursor.getString(0), BackupCopy(cursor.getString(1), cursor.getLong(2))))
                }
            }
            SafListing(
                rows,
                stillLoading = cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING),
                error = cursor.extras.getString(DocumentsContract.EXTRA_ERROR),
            )
        } ?: SafListing.NO_ANSWER
    }

    private suspend fun documentFor(name: String): Uri? =
        listing().idOf(name)?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it) }

    override suspend fun list(): List<BackupCopy> = withContext(Dispatchers.IO) {
        listing().some().map { it.copy }
    }

    override suspend fun listWhole(): List<BackupCopy> = withContext(Dispatchers.IO) {
        listing().whole().map { it.copy }
    }

    override suspend fun write(name: String, text: String): Unit = withContext(Dispatchers.IO) {
        writeBytes(name, text.toByteArray())
    }

    private suspend fun writeBytes(name: String, bytes: ByteArray) {
        val target = documentFor(name)
            ?: DocumentsContract.createDocument(resolver, parent, MIME, name)
            ?: error("the folder refused a new file $name")
        checkNotNull(resolver.openOutputStream(target, "wt")) { "no way to write $name" }.use { it.write(bytes) }
    }

    private suspend fun readBytes(name: String): ByteArray? =
        documentFor(name)?.let { uri -> resolver.opened(uri, name).use { it.readBytes() } }

    override suspend fun read(name: String): String? = withContext(Dispatchers.IO) {
        readBytes(name)?.decodeToString()?.takeIf { it.isNotBlank() }
    }

    override suspend fun delete(name: String): Unit = withContext(Dispatchers.IO) {
        documentFor(name)?.let { DocumentsContract.deleteDocument(resolver, it) }
    }

    override suspend fun keep(name: String, under: String): Kept = withContext(Dispatchers.IO) {
        val document = documentFor(name) ?: return@withContext Kept.SAFE
        runCatching { DocumentsContract.renameDocument(resolver, document, under) }.onFailure {
            val why = BackupPlace.withoutAddresses(it.toString())
            Diag.warn("backup", "$logged would not rename $name, so it is copied: $why")
        }
        if (documentFor(under) == null) copy(name, under)
        Kept.SAFE
    }

    private suspend fun copy(name: String, under: String) {
        val held = checkNotNull(readBytes(name)) { "$name went away before it was kept as $under" }
        writeBytes(under, held)
        check(held.contentEquals(readBytes(under))) { "$under did not come out the same as $name" }
    }

    private companion object {
        const val MIME = "application/json"
        const val LISTING_TRIES = 6
        const val LISTING_WAIT_MS = 1_500L
    }
}

class SafSingleFile(
    private val resolver: ContentResolver,
    private val document: Uri,
    place: BackupPlace,
) : BackupFolder {
    override val where: String = place.words
    override val logged: String = place.logged

    override suspend fun list(): List<BackupCopy> = withContext(Dispatchers.IO) {
        listOf(BackupCopy(DriveBackup.LATEST, modifiedAt()))
    }

    private fun modifiedAt(): Long =
        resolver.query(document, arrayOf(DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)
            ?.use { if (it.moveToFirst()) it.getLong(0) else 0L } ?: 0L

    override suspend fun write(name: String, text: String): Unit = withContext(Dispatchers.IO) {
        require(name == DriveBackup.LATEST) { "a single backup file holds only the latest backup" }
        checkNotNull(resolver.openOutputStream(document, "wt")) { "no way to write the backup file" }
            .use { it.write(text.toByteArray()) }
    }

    override suspend fun read(name: String): String? = withContext(Dispatchers.IO) {
        resolver.opened(document, "the backup file").use { it.readBytes().decodeToString() }.takeIf { it.isNotBlank() }
    }

    override suspend fun delete(name: String) = Unit

    override suspend fun keep(name: String, under: String): Kept =
        if (read(name) == null) Kept.SAFE else Kept.NO_ROOM
}

private fun ContentResolver.opened(uri: Uri, what: String): InputStream =
    openInputStream(uri) ?: throw IOException("no way to read $what")
