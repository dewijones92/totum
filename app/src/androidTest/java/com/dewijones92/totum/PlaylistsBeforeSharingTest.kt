package com.dewijones92.totum

import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupCodec
import com.dewijones92.totum.data.backup.BackupPlaylist
import com.dewijones92.totum.data.backup.BackupReadResult
import com.dewijones92.totum.playlists.PlaylistsBeforeSharing
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant
import java.time.temporal.ChronoUnit

class PlaylistsBeforeSharingTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val files = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
    private val named = arrayOf("${PlaylistsBeforeSharing.NAME} %")
    private val road = Backup(playlists = listOf(BackupPlaylist("Road", emptyList())))
    private val copies = PlaylistsBeforeSharing(context, { road })

    @After
    fun deleteThem() {
        context.contentResolver.delete(files, "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?", named)
    }

    private fun kept(): List<String> = buildList {
        val columns = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH)
        context.contentResolver.query(files, columns, "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?", named, null)
            ?.use { rows -> while (rows.moveToNext()) add("${rows.getLong(0)} ${rows.getString(1)}") }
    }

    @Test
    fun theCopyIsInDownloadsCanBeReadAndGoesAfterThirtyDays() = runBlocking {
        deleteThem()
        copies.keep()

        val (id, folder) = kept().single().split(" ")
        assertEquals("${PlaylistsBeforeSharing.FOLDER}/", folder)
        val text = context.contentResolver.openInputStream(files.buildUpon().appendPath(id).build())!!
            .use { it.readBytes().decodeToString() }
        assertEquals("Road", (BackupCodec.decode(text) as BackupReadResult.Ok).backup.playlists.single().name)

        copies.deleteOld(Instant.now().plus(29, ChronoUnit.DAYS))
        assertEquals(1, kept().size)
        copies.deleteOld(Instant.now().plus(31, ChronoUnit.DAYS))
        assertEquals(0, kept().size)
    }

    @Test
    fun withNoPlaylistsThereIsNothingToKeep() = runBlocking {
        deleteThem()
        PlaylistsBeforeSharing(context, { Backup() }).keep()
        assertEquals(0, kept().size)
    }
}
