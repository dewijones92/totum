package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.cli.Command
import com.dewijones92.totum.cli.serve.filing.MoveJournal
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class TidyShowsTest {

    private val root = Files.createTempDirectory("tidy-shows").toFile()
    private val series = File(root, "series").apply { mkdirs() }
    private val data = File(root, "data")
    private val env = mapOf("TOTUM_LIBRARY_SERIES" to series.path, "TOTUM_DATA" to data.path)
    private val said = mutableListOf<String>()

    @After
    fun clean() {
        root.deleteRecursively()
    }

    private fun split() {
        File(series, "Show.S01.720p-X").also { it.mkdirs() }.let { File(it, "Show.S01E01.mkv").writeText("one") }
        File(series, "Show.S01.720p-X (2)/Season 02").mkdirs()
        File(series, "Show.S01.720p-X (2)/Season 02/Show.S02E01.mkv").writeText("two")
    }

    @Test
    fun `without --apply nothing moves and no journal is written`() {
        split()

        val code = tidyShows(Command.LibraryTidyShows(apply = false), said::add, env::get, null)

        assertEquals(0, code)
        assertTrue(said.single(), "DRY RUN" in said.single())
        assertTrue(File(series, "Show.S01.720p-X/Show.S01E01.mkv").isFile)
        assertFalse(File(data, "library-moves.tsv").exists())
    }

    @Test
    fun `with --apply the files move and the journal records each move for the server to follow`() {
        split()

        val code = tidyShows(Command.LibraryTidyShows(apply = true), said::add, env::get, null)

        assertEquals(0, code)
        assertEquals("one", File(series, "Show/Season 01/Show.S01E01.mkv").readText())
        assertEquals("two", File(series, "Show/Season 02/Show.S02E01.mkv").readText())
        val moves = MoveJournal.inDataDir(data).pending()
        assertEquals(2, moves.size)
        assertTrue(
            moves.toString(),
            moves.any { (from, to) ->
                from.endsWith("Show.S01.720p-X/Show.S01E01.mkv") && to.endsWith("Show/Season 01/Show.S01E01.mkv")
            }
        )
    }

    @Test
    fun `no series library configured is said, not guessed`() {
        val code = tidyShows(Command.LibraryTidyShows(apply = false), said::add, { null }, null)

        assertEquals(1, code)
        assertTrue(said.single(), "TOTUM_LIBRARY_SERIES" in said.single())
    }
}
