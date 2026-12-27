package com.dewijones92.totum.cli.serve.filing

import com.dewijones92.totum.cli.serve.FilingProblems
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class ShowFilingTest {

    private val root = Files.createTempDirectory("show-filing").toFile()
    private val movies = File(root, "movies").apply { mkdirs() }
    private val series = File(root, "series").apply { mkdirs() }
    private val incoming = File(root, "totum").apply { mkdirs() }
    private val library = FolderLibrary(mapOf(Shelf.MOVIES to movies, Shelf.SERIES to series))
    private val problems = FilingProblems()
    private val lockedFolders = mutableListOf<File>()

    private val release = "My.Lamp.Is.Mended.S01.COMPLETE.720p.BluRay.x264-GalaxyTV[TGx]"
    private val episodeName = "My.Lamp.Is.Mended.S02E01.720p.WEB.h264-EDITH.mkv"
    private val torrentName = "My.Lamp.Is.Mended.S02.720p.WEB.h264-EDITH"

    @After
    fun clean() {
        lockedFolders.forEach { it.setWritable(true) }
        root.deleteRecursively()
    }

    private fun releaseFolder(writable: Boolean): File = File(series, release).apply {
        mkdirs()
        File(this, "My.Lamp.Is.Mended.S01E01.720p.BluRay.x264.mkv").writeText("one")
        if (!writable) {
            setWritable(false)
            lockedFolders += this
            assumeTrue("the test user can write to a read-only folder", !canWrite())
        }
    }

    private fun download() = File(incoming, "torrent-abc-1.media").apply { writeText("two") }

    private fun filer(decide: suspend (FileRequest) -> FilePlan) =
        LibraryFiler(library, null, decide = decide, problems = problems)

    private fun episode(folder: String) =
        FilePlan(FilePlan.Action.EPISODE, "series", folder, episodeName, "the brain's choice")

    @Test
    fun `an episode whose show folder cannot be written never gets a numbered sibling show folder`() = runBlocking {
        releaseFolder(writable = false)

        val outcome = filer { episode("$release/Season 02") }.file(download(), episodeName, torrentName)

        val moved = (outcome as LibraryFiler.Outcome.Moved).file
        assertEquals(File(series, "My Lamp Is Mended/Season 02/$episodeName").canonicalPath, moved.canonicalPath)
        assertEquals(listOf("My Lamp Is Mended", release).sorted(), series.list()!!.sorted())
        assertTrue(problems.current().toString(), problems.current().single().text.contains("twice"))
    }

    @Test
    fun `the next episode follows the first one into the clean folder with no fallback`() = runBlocking {
        releaseFolder(writable = false)
        val filer = filer { episode("$release/Season 02") }
        filer.file(download(), episodeName, torrentName)

        val second = "My.Lamp.Is.Mended.S02E02.720p.WEB.h264-EDITH.mkv"
        val outcome = filer.file(download(), second, torrentName) as LibraryFiler.Outcome.Moved

        assertEquals(File(series, "My Lamp Is Mended/Season 02/$second").canonicalPath, outcome.file.canonicalPath)
        assertFalse(outcome.note, "fallback" in outcome.note)
        assertEquals(1, problems.current().size)
    }

    @Test
    fun `an existing writable folder for the same show is used before any new one is made`() = runBlocking {
        releaseFolder(writable = false)
        File(series, "$release (2)/Season 02").mkdirs()

        val outcome = filer { episode("$release/Season 02") }.file(download(), episodeName, torrentName)

        val moved = outcome as LibraryFiler.Outcome.Moved
        assertEquals(File(series, "$release (2)/Season 02/$episodeName").canonicalPath, moved.file.canonicalPath)
        assertEquals(setOf(release, "$release (2)"), series.list()!!.toSet())
        assertTrue(moved.note, "an existing folder for the same show" in moved.note)
        assertTrue(problems.current().single().text, "twice" in problems.current().single().text)
    }

    @Test
    fun `when the clean name is taken and not writable too, a tagged copy of it is used, never a number`() =
        runBlocking {
            releaseFolder(writable = false)
            File(series, "My Lamp Is Mended/Season 01").mkdirs()
            File(series, "My Lamp Is Mended").also {
                it.setWritable(false)
                lockedFolders += it
            }
            assumeTrue("the test user can write to a read-only folder", !File(series, "My Lamp Is Mended").canWrite())

            val outcome = filer { episode("$release/Season 02") }.file(download(), episodeName, torrentName)

            val moved = (outcome as LibraryFiler.Outcome.Moved).file
            val tagged = "My Lamp Is Mended [totum-split]/Season 02/$episodeName"
            assertEquals(File(series, tagged).canonicalPath, moved.canonicalPath)
            assertTrue(series.list()!!.none { it.endsWith("(2)") })
            assertTrue(problems.current().single().text, "twice" in problems.current().single().text)
            assertTrue(ShowIdentity.sameShow("My Lamp Is Mended [totum-split]", release))
        }

    @Test
    fun `a film that has to go elsewhere is a home problem too, and the file's record says what happened`() =
        runBlocking {
            val locked = File(movies, "Zib 2018 1080p").apply { mkdirs() }
            locked.setWritable(false)
            lockedFolders += locked
            assumeTrue("the test user can write to a read-only folder", !locked.canWrite())
            val plan = FilePlan(FilePlan.Action.MOVIE, "movies", "Zib 2018 1080p", "Zib.mkv", "the brain's film")

            val outcome = filer { plan }.file(download(), "Zib.2018.1080p.mkv", null)

            val moved = outcome as LibraryFiler.Outcome.Moved
            assertEquals(File(movies, "Zib (2018)/Zib (2018).mkv").canonicalPath, moved.file.canonicalPath)
            assertTrue(moved.note, "the brain's film" in moved.note && "fallback" in moved.note)
            assertTrue(problems.current().single().text, "twice" in problems.current().single().text)
        }

    @Test
    fun `a plan that needed no fallback records its reason and raises no problem`() = runBlocking {
        val outcome = filer { episode("My Lamp Is Mended/Season 02") }.file(download(), episodeName, torrentName)

        val moved = outcome as LibraryFiler.Outcome.Moved
        assertEquals("EPISODE series/My Lamp Is Mended/Season 02: the brain's choice", moved.note)
        assertTrue(problems.current().isEmpty())
    }

    @Test
    fun `a new show folder the brain invents is snapped onto the folder the show already has`() = runBlocking {
        releaseFolder(writable = true)

        val outcome = filer { episode("My Lamp Is Mended/Season 02") }.file(download(), episodeName, torrentName)

        val moved = (outcome as LibraryFiler.Outcome.Moved).file
        assertEquals(File(series, "$release/Season 02/$episodeName").canonicalPath, moved.canonicalPath)
        assertEquals(listOf(release), series.list()!!.toList())
    }

    @Test
    fun `a clean folder for the show is preferred over a release named one`() = runBlocking {
        releaseFolder(writable = true)
        File(series, "My Lamp Is Mended (2019)/Season 01").mkdirs()

        val outcome = filer { episode("$release/Season 02") }.file(download(), episodeName, torrentName)

        val moved = (outcome as LibraryFiler.Outcome.Moved).file
        assertEquals(
            File(series, "My Lamp Is Mended (2019)/Season 02/$episodeName").canonicalPath,
            moved.canonicalPath,
        )
    }

    @Test
    fun `the plan snapping puts a release named show folder onto the show's clean folder`() {
        val listed = ListedLibrary(
            listOf(
                "series/",
                "series/$release/",
                "series/$release/My.Lamp.Is.Mended.S01E01.mkv",
                "series/My Lamp Is Mended (2019)/",
                "series/My Lamp Is Mended (2019)/Season 01/",
            ),
        )

        val snapped = PlanCheck.snapped(episode("$release/Season 02"), listed)

        assertEquals("My Lamp Is Mended (2019)/Season 02", snapped.folder)
    }

    @Test
    fun `a new show carries its year when the release names one`() {
        val plan = Filing.byRules("Doctor.Owl.2005.S01E01.720p.mkv", ListedLibrary(listOf("series/")))

        assertEquals("Doctor Owl (2005)/Season 01", plan.folder)
    }

    @Test
    fun `a new show without a year in its release is just the title`() {
        val plan = Filing.byRules(episodeName, ListedLibrary(listOf("series/")), torrentName)

        assertEquals("My Lamp Is Mended/Season 02", plan.folder)
    }

    @Test
    fun `the brain is told which folders already hold the same show, the clean one first`() {
        val listed = ListedLibrary(
            listOf(
                "series/",
                "series/$release/",
                "series/My Lamp Is Mended (2019)/",
                "series/My Lamp Is Mended Extras/",
                "series/My Lamp Is Mended Bloopers/",
                "series/My Lamp Is Mended Outtakes/",
            ),
        )

        val context = Filing.context(episodeName, listed, torrentName)

        val line = context.lines().first { "same show" in it.lowercase() }
        assertTrue(line, line.indexOf("My Lamp Is Mended (2019)") in 0 until line.indexOf(release))
        assertFalse(line, "Extras" in line)
    }
}
