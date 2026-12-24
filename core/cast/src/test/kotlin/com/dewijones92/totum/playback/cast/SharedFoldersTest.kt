package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SharedFoldersTest {

    private val phone = Files.createTempDirectory("shared-folders").toFile()
    private val storage = File(phone, "storage").apply { mkdirs() }
    private val app = File(phone, "app/files").apply { mkdirs() }
    private val downloads = File(app, "downloads").apply { mkdirs() }
    private val files = SharedFiles(sharesFrom = listOf(storage, downloads))

    private fun fileIn(folder: File, name: String): File =
        File(folder, name).apply { writeBytes(ByteArray(16) { it.toByte() }) }

    private fun share(file: File, sharing: Sharing = Sharing.MEDIA): String? =
        files.open(file, "http://phone:1", "a1b2c3d4e5f60718", sharing)

    @Test
    fun `a file in shared storage or in a media folder of the app is shared`() {
        val album = File(storage, "Music/Album").apply { mkdirs() }

        assertNotNull(share(fileIn(album, "song.mp3")))
        assertNotNull(share(fileIn(downloads, "episode.m4a")))
        assertNotNull(share(fileIn(storage, "beach.jpg"), Sharing.PICTURE))
    }

    @Test
    fun `a file anywhere else is not shared, whatever its type`() {
        val own = fileIn(app, "clip.mp4")
        val picture = fileIn(app, "picture.jpg")

        assertNull(share(own))
        assertNull(share(picture))
        assertNull(share(picture, Sharing.PICTURE))
        assertEquals(0, files.held())
    }

    @Test
    fun `a folder whose name only starts like a shared one is not that folder`() {
        val alike = File(phone, "storage-of-mine").apply { mkdirs() }

        assertNull(share(fileIn(alike, "clip.mp4")))
    }

    @Test
    fun `a path is judged by where it ends up`() {
        fileIn(app, "clip.mp4")
        val inside = fileIn(downloads, "kept.mp4")

        assertNull(share(File(downloads, "../clip.mp4")))
        assertNotNull(share(File(app, "downloads/../downloads/${inside.name}")))
    }

    @Test
    fun `a link is judged by the file it points to, its folder and its type`() {
        val own = fileIn(app, "clip.mp4")
        val notes = fileIn(downloads, "notes.json")
        val kept = fileIn(downloads, "kept.mp4")
        val toOwn = Files.createSymbolicLink(File(storage, "a.mp4").toPath(), own.toPath()).toFile()
        val toNotes = Files.createSymbolicLink(File(storage, "b.mp4").toPath(), notes.toPath()).toFile()
        val toKept = Files.createSymbolicLink(File(storage, "c.mp4").toPath(), kept.toPath()).toFile()

        assertNull(share(toOwn))
        assertNull(share(toNotes))
        assertTrue(share(toKept).orEmpty().endsWith("/media.mp4"))
    }

    @Test
    fun `with no folder named nothing is shared`() {
        val none = SharedFiles()

        assertNull(none.open(fileIn(storage, "song.mp3"), "http://phone:1", "a1b2c3d4e5f60718", Sharing.MEDIA))
    }
}
