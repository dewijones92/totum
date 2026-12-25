package com.dewijones92.totum.cli.serve.filing

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.Instant

class LostFilingsTest {

    private val root = Files.createTempDirectory("lost-filings").toFile()
    private val movies = File(root, "movies").apply { mkdirs() }
    private val series = File(root, "series").apply { mkdirs() }
    private val lost = LostFilings(FolderLibrary(mapOf(Shelf.MOVIES to movies, Shelf.SERIES to series)))
    private val now = Instant.now()

    @After
    fun clean() {
        root.deleteRecursively()
    }

    private fun video(shelf: File, path: String) = File(shelf, path).apply {
        parentFile.mkdirs()
        writeText("video")
    }

    @Test
    fun `an episode is found by its show and its number`() {
        val third = video(series, "Slow Horses (2022)/Season 02/Slow.Horses.S02E03.mkv")
        video(series, "Slow Horses (2022)/Season 02/Slow.Horses.S02E04.mkv")
        video(series, "Peep Show/Season 02/Peep.Show.S02E03.mkv")

        val found = lost.find("Slow.Horses.S02E03.1080p.mkv", "Slow.Horses.S02.1080p", now, emptySet())

        assertEquals(third, found)
    }

    @Test
    fun `a file another record already holds is not taken`() {
        val held = video(movies, "Zog (2018)/Zog (2018).mkv")

        assertNull(lost.find("Zog.2018.1080p.mkv", null, now, setOf(held.canonicalPath)))
    }

    @Test
    fun `another year, another kind of file and a film with no year are not taken`() {
        video(movies, "Zog (1999)/Zog (1999).mkv")
        video(movies, "Bean (1997)/Bean (1997).avi")
        video(movies, "Up/Up.mkv")

        assertNull(lost.find("Zog.2018.1080p.mkv", null, now, emptySet()))
        assertNull(lost.find("Bean.1997.1080p.mkv", null, now, emptySet()))
        assertNull(lost.find("Up.mkv", null, now, emptySet()))
    }

    @Test
    fun `an empty library finds nothing`() {
        assertNull(lost.find("Zog.2018.1080p.mkv", null, now, emptySet()))
    }
}
