package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.MediaItemId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class DownloadNotesOriginTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val id = MediaItemId("ep-1")

    private fun notes() = DownloadNotes(File(tempFolder.root, "download-notes.txt"))

    @Test
    fun `a Wi-Fi only origin survives the app stopping`() {
        notes().origin(id, DownloadOrigin.WIFI_ONLY)

        assertEquals(DownloadOrigin.WIFI_ONLY, notes().originOf(id))
    }

    @Test
    fun `an automatic origin still survives the app stopping`() {
        notes().origin(id, DownloadOrigin.AUTOMATIC)

        assertEquals(DownloadOrigin.AUTOMATIC, notes().originOf(id))
    }

    @Test
    fun `an item has one origin, the latest, and a hand start clears the rest`() {
        val first = notes()
        first.origin(id, DownloadOrigin.AUTOMATIC)
        first.origin(id, DownloadOrigin.WIFI_ONLY)
        assertEquals(DownloadOrigin.WIFI_ONLY, notes().originOf(id))

        first.origin(id, DownloadOrigin.HAND)

        assertEquals(DownloadOrigin.HAND, notes().originOf(id))
    }

    @Test
    fun `the notes are replaced whole and never emptied where they stand`() {
        val file = File(tempFolder.root, "download-notes.txt")
        notes().origin(id, DownloadOrigin.WIFI_ONLY)
        val before = file.readText()
        val sameFile = File(tempFolder.root, "seen-by-a-reader.txt")
        Files.createLink(sameFile.toPath(), file.toPath())

        notes().origin(id, DownloadOrigin.AUTOMATIC)

        assertEquals("the old notes stay whole until the new ones are", before, sameFile.readText())
        assertEquals(DownloadOrigin.AUTOMATIC, notes().originOf(id))
    }

    @Test
    fun `restarts that moved bytes are forgotten, so only fruitless restarts count`() {
        val first = notes()
        repeat(2) {
            first.restarts.startedAgain(id)
            first.restarts.beganToFetch(id)
        }
        assertEquals(2, notes().restarts.of(id))

        first.restarts.forget(id)

        assertEquals(0, notes().restarts.of(id))
    }
}
