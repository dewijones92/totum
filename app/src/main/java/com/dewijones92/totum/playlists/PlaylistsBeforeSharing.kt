package com.dewijones92.totum.playlists

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Environment
import android.provider.MediaStore
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupCodec
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * The playlists as they were before this device first shared them (ADR 296), as a backup file in Downloads, where
 * Import and export > Restore can open it. Each is deleted after 30 days.
 */
class PlaylistsBeforeSharing(
    private val context: Context,
    private val playlists: suspend () -> Backup,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val files = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    suspend fun keep() {
        val backup = playlists()
        if (backup.playlists.isEmpty()) return Diag.log(TAG, "dewidebug no playlists yet, so no copy before the join")
        val text = BackupCodec.encode(backup)
        withContext(io) {
            val row = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$NAME ${LocalDate.now()}.json")
                put(MediaStore.MediaColumns.MIME_TYPE, "application/json")
                put(MediaStore.MediaColumns.RELATIVE_PATH, FOLDER)
            }
            val uri = context.contentResolver.insert(files, row) ?: throw IOException("Downloads took no new file")
            val out = context.contentResolver.openOutputStream(uri) ?: throw IOException("the file cannot be written")
            out.use { it.write(text.toByteArray()) }
        }
        Diag.log(TAG, "dewidebug kept a copy of ${backup.playlists.size} playlist(s) in Downloads before the join")
    }

    suspend fun deleteOld(now: Instant = Instant.now()): Int = withContext(io) {
        val before = now.minus(DAYS_KEPT, ChronoUnit.DAYS).epochSecond
        val old = buildList {
            context.contentResolver.query(
                files,
                arrayOf(MediaStore.MediaColumns._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.MediaColumns.DATE_ADDED} < ? AND " +
                    "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ?",
                arrayOf("$NAME %", before.toString(), context.packageName),
                null,
            )?.use { rows -> while (rows.moveToNext()) add(ContentUris.withAppendedId(files, rows.getLong(0))) }
        }
        old.sumOf { context.contentResolver.delete(it, null, null) }.also { gone ->
            if (old.isNotEmpty()) Diag.log(TAG, "dewidebug deleted $gone of ${old.size} old copies from before sharing")
        }
    }

    companion object {
        const val NAME = "Totum playlists before sharing"
        val FOLDER = "${Environment.DIRECTORY_DOWNLOADS}/Totum"
        const val DAYS_KEPT = 30L
        private const val TAG = "playlists"
    }
}
