package com.dewijones92.totum.backup.drive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException

class SafListingTest {

    private val latest = SafRow("id-1", BackupCopy(DriveBackup.LATEST, 5))

    @Test
    fun `a folder that answered and holds nothing is empty`() {
        assertEquals(emptyList<SafRow>(), SafListing(emptyList()).some())
        assertNull(SafListing(emptyList()).idOf(DriveBackup.LATEST))
    }

    @Test
    fun `no answer, still loading and an error are never an empty folder`() {
        val unanswered = listOf(
            SafListing.NO_ANSWER,
            SafListing(emptyList(), stillLoading = true),
            SafListing(emptyList(), error = "offline"),
        )
        unanswered.forEach { listing ->
            assertThrows(IOException::class.java) { listing.some() }
            assertThrows(IOException::class.java) { listing.whole() }
            assertThrows(IOException::class.java) { listing.idOf(DriveBackup.LATEST) }
        }
    }

    @Test
    fun `part of a list finds what is in it, and never says a file is missing`() {
        val part = SafListing(listOf(latest), stillLoading = true)

        assertEquals(listOf(latest), part.some())
        assertEquals("id-1", part.idOf(DriveBackup.LATEST))
        assertThrows(IOException::class.java) { part.idOf("totum-backup-2026-12-24.json") }
        assertThrows(IOException::class.java) { part.whole() }
    }
}
