package com.dewijones92.totum.cli.serve.filing

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ShowTidyTest {

    private val root = Files.createTempDirectory("show-tidy").toFile()
    private val series = File(root, "series").apply { mkdirs() }
    private val library = FolderLibrary(mapOf(Shelf.SERIES to series))
    private val locked = mutableListOf<File>()

    private val release = "My.Life.Is.Murder.S01.COMPLETE.720p.BluRay.x264-GalaxyTV[TGx]"

    @After
    fun clean() {
        locked.forEach { it.setWritable(true) }
        root.deleteRecursively()
    }

    private fun file(path: String, text: String = path): File = File(series, path).apply {
        parentFile.mkdirs()
        writeText(text)
    }

    private fun splitShow() {
        file("$release/My.Life.Is.Murder.S01E01.720p.BluRay.mkv")
        file("$release/My.Life.Is.Murder.S01E02.720p.BluRay.mkv")
        file("$release/Sample/sample.mkv")
        file("$release/poster.jpg")
        file("$release (2)/Season 02/My.Life.Is.Murder.S02E01.720p.WEB.mkv")
        file("$release (2)/Season 02/My.Life.Is.Murder.S02E02.720p.WEB.mkv")
    }

    private fun tidy() = ShowTidy(library)

    @Test
    fun `a dry run says what would move and changes nothing`() {
        splitShow()
        val before = series.walkTopDown().map { it.path }.toSet()

        val plan = tidy().plan()
        val report = tidy().report(plan, null)

        val group = plan.groups.single()
        assertEquals("My Life Is Murder", group.target)
        assertFalse(group.targetExists)
        assertEquals(4, group.moves.size)
        assertEquals(2, group.left.size)
        assertTrue(report, "DRY RUN" in report && "--apply" in report)
        assertTrue(report, "My Life Is Murder/Season 02/My.Life.Is.Murder.S02E01.720p.WEB.mkv" in report)
        assertEquals(before, series.walkTopDown().map { it.path }.toSet())
    }

    @Test
    fun `apply folds every season into one Title tree and deletes nothing`() {
        splitShow()
        val tidy = tidy()

        val applied = tidy.apply(tidy.plan())

        assertEquals(4, applied.done.size)
        assertTrue(applied.failed.isEmpty())
        assertEquals(2, File(series, "My Life Is Murder/Season 01").list()!!.size)
        assertEquals(2, File(series, "My Life Is Murder/Season 02").list()!!.size)
        assertTrue(File(series, "$release/Sample/sample.mkv").isFile)
        assertTrue(File(series, "$release/poster.jpg").isFile)
        assertTrue(File(series, "$release (2)/Season 02").isDirectory)
    }

    @Test
    fun `an existing clean folder is the target and its own season folder names are used`() {
        file("My Life Is Murder (2019)/Season 1/My.Life.Is.Murder.S01E01.mkv")
        file("$release/My.Life.Is.Murder.S01E02.720p.mkv")
        file("$release/My.Life.Is.Murder.S02E01.720p.mkv")

        val group = tidy().plan().groups.single()

        assertEquals("My Life Is Murder (2019)", group.target)
        assertTrue(group.targetExists)
        val to = group.moves.map { it.to.relativeTo(series).path }.sorted()
        assertEquals(
            listOf(
                "My Life Is Murder (2019)/Season 02/My.Life.Is.Murder.S02E01.720p.mkv",
                "My Life Is Murder (2019)/Season 1/My.Life.Is.Murder.S01E02.720p.mkv",
            ),
            to,
        )
    }

    @Test
    fun `a file is never overwritten`() {
        file("My Life Is Murder/Season 01/My.Life.Is.Murder.S01E01.mkv", "already there")
        val source = file("$release/My.Life.Is.Murder.S01E01.mkv", "from the release")

        val tidy = tidy()
        val plan = tidy.plan()
        val applied = tidy.apply(plan)

        assertTrue(applied.done.isEmpty())
        val theirs = File(series, "My Life Is Murder/Season 01/My.Life.Is.Murder.S01E01.mkv")
        assertEquals("already there", theirs.readText())
        assertEquals("from the release", source.readText())
        val why = plan.groups.single().left.single().why
        assertTrue(why, "already exists" in why)
    }

    @Test
    fun `a title shared by two different years is skipped, and a lone folder is left alone`() {
        file("Doctor Who (1963)/Season 01/Doctor.Who.S01E01.mkv")
        file("Doctor Who (2005)/Season 01/Doctor.Who.S01E01.mkv")
        file("Slow Horses/Season 01/Slow.Horses.S01E01.mkv")

        val plan = tidy().plan()

        assertTrue(plan.groups.isEmpty())
        assertEquals(listOf("Doctor Who (1963)", "Doctor Who (2005)"), plan.skipped.single().folders)
        assertTrue(tidy().report(plan, null), "different years" in tidy().report(plan, null))
    }

    @Test
    fun `a folder the user cannot write to is a blocked move that stays put on apply`() {
        splitShow()
        val readOnly = File(series, release).also {
            it.setWritable(false)
            locked += it
        }
        assumeTrue("the test user can write to a read-only folder", !readOnly.canWrite())
        val tidy = tidy()
        val plan = tidy.plan()

        val applied = tidy.apply(plan)

        val blocked = plan.groups.single().moves.mapNotNull { it.blocker }
        assertEquals(2, blocked.size)
        assertTrue(blocked.toString(), blocked.all { "not writable" in it })
        assertEquals(2, applied.done.size)
        assertEquals(2, applied.failed.size)
        assertTrue(File(series, "$release/My.Life.Is.Murder.S01E01.720p.BluRay.mkv").isFile)
        assertTrue(File(series, "My Life Is Murder/Season 02/My.Life.Is.Murder.S02E01.720p.WEB.mkv").isFile)
    }

    @Test
    fun `a sample or extras folder is not taken for an episode`() {
        file("$release/My.Life.Is.Murder.S01E01.mkv")
        file("$release/Extras/Behind.the.scenes.S01E01.mkv")
        file("$release (2)/Season 02/My.Life.Is.Murder.S02E01.mkv")

        val group = tidy().plan().groups.single()

        assertEquals(2, group.moves.size)
        assertEquals("looks like an extra or a sample", group.left.single().why)
    }
}
