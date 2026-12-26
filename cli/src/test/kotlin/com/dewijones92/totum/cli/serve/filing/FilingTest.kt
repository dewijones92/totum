package com.dewijones92.totum.cli.serve.filing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FilingTest {

    private val library = ListedLibrary(
        listOf(
            "series/",
            "series/Slow Otters/",
            "series/Slow Otters/Series 1/",
            "series/Slow Otters/Series 1/Slow.Otters.S01E01.mkv",
            "series/Slow Otters/Series 2/Slow.Otters.S02E01.mkv",
            "series/Agneta Crispins Pellew S01-S13/s10/Agneta_Crispins_Pellew_S10E01_x265.mkv",
            "series/Pond Show/Pond Show S03/Pond.Show.S03E01.avi",
            "movies/",
            "movies/Lumo.2021.1080p.WEBRip.x265-RARBG/Lumo.2021.1080p.WEBRip.x265-RARBG.mp4",
            "movies/Elderberry.2023.1080p.mkv",
            "movies/Empty Folder/",
        ),
    )

    private fun plan(action: FilePlan.Action, shelf: String, folder: String, file: String) =
        FilePlan(action, shelf, folder, file, "test")

    @Test
    fun `an episode name is recognised however it is written`() {
        listOf(
            "Slow.Otters.S02E03.mkv",
            "Agneta_Crispins_Pellew_S10E04_x265.mkv",
            "DaOliBShowS02E03.avi",
            "show s1 e2.mkv"
        )
            .forEach { assertTrue(it, Filing.isEpisode(it)) }
        listOf("Lumo.2021.1080p.mkv", "Ottenweiler.2023.x265.mkv").forEach { assertFalse(it, Filing.isEpisode(it)) }
    }

    @Test
    fun `the listed library knows folders, files and empty folders`() {
        assertEquals(listOf("Series 1", "Series 2"), library.dirs(Shelf.SERIES, "Slow Otters"))
        assertEquals(listOf("Elderberry.2023.1080p.mkv"), library.files(Shelf.MOVIES, ""))
        assertTrue(library.exists(Shelf.MOVIES, "Empty Folder"))
        assertFalse(library.exists(Shelf.MOVIES, "Nothing Here"))
    }

    @Test
    fun `hiding a folder hides everything under it`() {
        val hidden = library.hiding(setOf("movies/Lumo.2021.1080p.WEBRip.x265-RARBG"))
        assertFalse(hidden.exists(Shelf.MOVIES, "Lumo.2021.1080p.WEBRip.x265-RARBG"))
        assertTrue(hidden.exists(Shelf.MOVIES, "Empty Folder"))
    }

    @Test
    fun `rules put a new episode in the season folder the show already has`() {
        val p = Filing.byRules("Slow.Otters.S02E03.1080p.mkv", library)
        assertEquals(FilePlan.Action.EPISODE, p.action)
        assertEquals("Slow Otters/Series 2", p.folder)
        assertEquals("Slow.Otters.S02E03.1080p.mkv", p.fileName)
    }

    @Test
    fun `rules find a season folder named s10 and make one when the season is new`() {
        assertEquals(
            "Agneta Crispins Pellew S01-S13/s10",
            Filing.byRules("Agneta_Crispins_Pellew_S10E04_x265.mkv", library).folder,
        )
        assertEquals("Slow Otters/Season 05", Filing.byRules("Slow.Otters.S05E01.mkv", library).folder)
    }

    @Test
    fun `rules give a new film its own Title (Year) folder`() {
        val p = Filing.byRules("Dorn.Part.Two.2024.1080p.WEBRip.x265.mkv", library)
        assertEquals(FilePlan.Action.MOVIE, p.action)
        assertEquals("Dorn Part Two (2024)", p.folder)
        assertEquals("Dorn Part Two (2024).mkv", p.fileName)
    }

    @Test
    fun `rules use the torrent's name when the file's says nothing`() {
        val p = Filing.byRules("[Prof] S01E01 - To You.mkv", library, from = "Pond Show S03")
        assertEquals("Pond Show/Season 01", p.folder)
    }

    @Test
    fun `the context shows the matching show's folders and files`() {
        val context = Filing.context("Slow.Otters.S02E03.mkv", library)
        assertTrue(context, "Slow Otters/Series 2/" in context)
        assertTrue(context, "Slow.Otters.S02E01.mkv" in context)
        assertTrue(context, "Every top-level name in \"movies\"" in context)
    }

    @Test
    fun `a plan that escapes the library or loses its extension is refused`() {
        val name = "Film.2020.mkv"
        assertNull(PlanCheck.problem(plan(FilePlan.Action.MOVIE, "movies", "Film (2020)", "Film (2020).mkv"), name))
        assertNull(PlanCheck.problem(plan(FilePlan.Action.LEAVE, "", "", ""), name))
        listOf(
            plan(FilePlan.Action.MOVIE, "movies", "../etc", "x.mkv"),
            plan(FilePlan.Action.MOVIE, "movies", "/abs", "x.mkv"),
            plan(FilePlan.Action.MOVIE, "movies", "", "x.mkv"),
            plan(FilePlan.Action.MOVIE, "music", "Film", "x.mkv"),
            plan(FilePlan.Action.MOVIE, "movies", "Film", "a/x.mkv"),
            plan(FilePlan.Action.MOVIE, "movies", "Film", "Film (2020).mp4"),
        ).forEach { assertNotNull(it.toString(), PlanCheck.problem(it, name)) }
    }

    @Test
    fun `a folder name copied with a changed separator snaps to the folder that exists`() {
        val p = PlanCheck.snapped(plan(FilePlan.Action.EPISODE, "series", "slow.otters/Series-2", "x.mkv"), library)
        assertEquals("Slow Otters/Series 2", p.folder)
        val fresh = PlanCheck.snapped(
            plan(FilePlan.Action.EPISODE, "series", "Slow Otters/Season 05", "x.mkv"),
            library
        )
        assertEquals("Slow Otters/Season 05", fresh.folder)
    }

    @Test
    fun `a show's name written twice is taken once when the doubled folder does not exist`() {
        val p = PlanCheck.snapped(
            plan(FilePlan.Action.EPISODE, "series", "Slow Otters/Slow Otters/Series 2", "x.mkv"),
            library
        )
        assertEquals("Slow Otters/Series 2", p.folder)
    }

    @Test
    fun `a plan naming a different episode from the file is refused`() {
        val name = "Agneta_Crispins_Pellew_S01E03_x265.mkv"
        assertNotNull(
            PlanCheck.problem(plan(FilePlan.Action.EPISODE, "series", "Pellew/s03", "Pellew_S03E03.mkv"), name)
        )
        assertNull(
            PlanCheck.problem(plan(FilePlan.Action.EPISODE, "series", "Pellew/s01", "Pellew - S01E03.mkv"), name)
        )
    }

    @Test
    fun `the context shows close folders from both libraries, whichever the name suggests`() {
        val context = Filing.context("01e06 Belief.avi", library, from = "Pond Show")
        assertTrue(context, "Pond Show/Pond Show S03/" in context)
        assertTrue(context, "Library \"movies\"" in context)
    }
}
