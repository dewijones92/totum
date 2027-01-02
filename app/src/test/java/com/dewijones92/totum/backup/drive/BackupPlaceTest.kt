package com.dewijones92.totum.backup.drive

import com.dewijones92.totum.R
import com.dewijones92.totum.ui.settings.backupPlaceLabelRes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPlaceTest {

    private fun folder(uri: String) = BackupPlace.of(BackupLocation(uri, isFolder = true))
    private fun file(uri: String) = BackupPlace.of(BackupLocation(uri, isFolder = false))

    @Test
    fun `a folder on the phone's own storage is never called Drive`() {
        val place = folder("content://com.android.externalstorage.documents/tree/primary%3ADocuments%2FTotum")

        assertEquals("the folder Documents/Totum on this phone", place.words)
        assertTrue(place.onlyOnThisPhone)
    }

    @Test
    fun `a file in the phone's Downloads list is on this phone`() {
        val place = file("content://com.android.providers.downloads.documents/document/msf%3A12")

        assertEquals("a file on this phone", place.words)
        assertTrue(place.onlyOnThisPhone)
    }

    @Test
    fun `Drive is Drive, and its opaque address is not shown`() {
        val place = file("content://com.google.android.apps.docs.storage/document/acc%3D1%3Bdoc%3Dencoded%3Dabc")

        assertEquals("a file on Google Drive", place.words)
        assertFalse(place.onlyOnThisPhone)
    }

    @Test
    fun `a memory card is neither Drive nor the phone alone`() {
        val place = folder("content://com.android.externalstorage.documents/tree/1A2B-3C4D%3ABackups")

        assertEquals("a folder on a memory card or USB drive", place.words)
        assertFalse(place.onlyOnThisPhone)
    }

    @Test
    fun `any other app is named by its provider`() {
        val place = folder("content://org.nextcloud.documents/tree/8f%2F12")

        assertEquals("a folder in another app (org.nextcloud.documents)", place.words)
        assertFalse(place.onlyOnThisPhone)
    }

    @Test
    fun `what is logged names the provider, never the address`() {
        val location = BackupLocation(
            "content://com.android.externalstorage.documents/tree/primary%3APrivate%20name",
            isFolder = true,
        )
        val error = "java.lang.SecurityException: Permission Denial: opening ${location.uri} from pid 7"

        assertEquals("folder on phone [com.android.externalstorage.documents]", location.toString())
        assertEquals(
            "java.lang.SecurityException: Permission Denial: opening " +
                "[an address of com.android.externalstorage.documents] from pid 7",
            BackupPlace.withoutAddresses(error),
        )
    }

    @Test
    fun `each backup destination kind maps to its own settings label`() {
        assertEquals(R.string.drive_backup_place_drive, backupPlaceLabelRes(BackupPlace.Kind.DRIVE))
        assertEquals(R.string.drive_backup_place_phone, backupPlaceLabelRes(BackupPlace.Kind.PHONE))
        assertEquals(R.string.drive_backup_place_removable, backupPlaceLabelRes(BackupPlace.Kind.REMOVABLE))
        assertEquals(R.string.drive_backup_place_other, backupPlaceLabelRes(BackupPlace.Kind.OTHER_APP))
    }
}
