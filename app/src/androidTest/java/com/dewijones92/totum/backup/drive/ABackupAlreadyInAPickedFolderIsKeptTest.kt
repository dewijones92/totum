package com.dewijones92.totum.backup.drive

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

class ABackupAlreadyInAPickedFolderIsKeptTest {

    private class Documents(val dir: File) : ContentProvider() {
        val names = linkedMapOf<String, String>()
        var renames = true
        var loadingFor = 0
        var error: String? = null

        fun put(name: String, text: String): String {
            val id = "doc-${names.size}"
            names[id] = name
            File(dir, id).writeText(text)
            return id
        }

        fun text(name: String): String = File(dir, names.entries.single { it.value == name }.key).readText()

        override fun query(
            uri: Uri,
            projection: Array<String>?,
            selection: String?,
            selectionArgs: Array<String>?,
            sortOrder: String?,
        ): Cursor = MatrixCursor(checkNotNull(projection)).also { cursor ->
            val loading = loadingFor > 0
            if (loading) loadingFor--
            if (!loading && error == null) names.forEach { (id, name) -> cursor.addRow(arrayOf<Any>(id, name, 1_000L)) }
            cursor.extras = Bundle().apply {
                putBoolean(DocumentsContract.EXTRA_LOADING, loading)
                putString(DocumentsContract.EXTRA_ERROR, error)
            }
        }

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
            val asked = checkNotNull(extras)
            val uri = checkNotNull(asked.getParcelable("uri", Uri::class.java))
            val name = checkNotNull(asked.getString(Document.COLUMN_DISPLAY_NAME))
            val id = when (method) {
                "android:renameDocument" -> {
                    if (!renames) throw UnsupportedOperationException("no renaming here")
                    DocumentsContract.getDocumentId(uri).also { names[it] = name }
                }
                "android:createDocument" -> put(name, "")
                else -> error("not expected: $method")
            }
            return Bundle().apply { putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(TREE, id)) }
        }

        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(
                File(dir, DocumentsContract.getDocumentId(uri)),
                ParcelFileDescriptor.parseMode(mode),
            )

        override fun onCreate(): Boolean = true
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?): Int = 0
        override fun update(uri: Uri, values: ContentValues?, where: String?, whereArgs: Array<String>?): Int = 0
    }

    private val dir = File(
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir,
        "picked-folder-test",
    ).apply { mkdirs() }
    private val documents = Documents(dir)
    private val folder = SafTreeFolder(
        ContentResolver.wrap(documents),
        TREE,
        BackupLocation(TREE.toString(), isFolder = true).place,
    )

    @After
    fun tidy() {
        dir.deleteRecursively()
    }

    @Test
    fun itIsRenamedAndTheNewBackupGoesBesideIt() = runBlocking {
        documents.put(DriveBackup.LATEST, OLD)

        assertEquals(Kept.SAFE, folder.keep(DriveBackup.LATEST, KEPT))
        folder.write(DriveBackup.LATEST, "new")

        assertEquals(OLD, documents.text(KEPT))
        assertEquals("new", documents.text(DriveBackup.LATEST))
    }

    @Test
    fun whereRenamingIsNotAllowedItIsCopied() = runBlocking {
        documents.put(DriveBackup.LATEST, OLD)
        documents.renames = false

        assertEquals(Kept.SAFE, folder.keep(DriveBackup.LATEST, KEPT))
        folder.write(DriveBackup.LATEST, "new")

        assertEquals(OLD, documents.text(KEPT))
        assertEquals("new", documents.text(DriveBackup.LATEST))
    }

    @Test
    fun aFolderStillLoadingIsWaitedFor() = runBlocking {
        documents.put(DriveBackup.LATEST, OLD)
        documents.loadingFor = 2

        assertEquals(listOf(DriveBackup.LATEST), folder.listWhole().map { it.name })
    }

    @Test
    fun aFolderThatAnswersWithAnErrorIsNotEmpty() = runBlocking {
        documents.error = "offline"

        val failure = runCatching { folder.list() }.exceptionOrNull()

        assertTrue("$failure", failure is IOException && "offline" in "${failure.message}")
    }

    @Test
    fun oneFileWithABackupInItHasNoRoomForAnother() = runBlocking {
        val held = DocumentsContract.buildDocumentUriUsingTree(TREE, documents.put("mine.json", OLD))
        val empty = DocumentsContract.buildDocumentUriUsingTree(TREE, documents.put("new.json", ""))
        val place = BackupLocation(held.toString(), isFolder = false).place

        assertEquals(Kept.NO_ROOM, SafSingleFile(ContentResolver.wrap(documents), held, place).keep("a", "b"))
        assertEquals(Kept.SAFE, SafSingleFile(ContentResolver.wrap(documents), empty, place).keep("a", "b"))
    }

    private companion object {
        val TREE: Uri = Uri.parse("content://com.dewijones92.totum.test.documents/tree/root")
        const val OLD = "the good old backup"
        const val KEPT = "totum-backup-kept-2026-12-24-latest.json"
    }
}
