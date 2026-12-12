package com.dewijones92.totum.cli.serve.filing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowIdentityTest {

    private val release = "My.Life.Is.Murder.S01.COMPLETE.720p.BluRay.x264-GalaxyTV[TGx]"

    @Test
    fun `a release folder and a clean folder are the same show`() {
        assertTrue(ShowIdentity.sameShow(release, "My Life Is Murder (2019)"))
        assertTrue(ShowIdentity.sameShow("My.Life.Is.Murder.S02E01.720p.WEB.mkv", release))
        assertTrue(ShowIdentity.sameShow("$release (2)", "My Life Is Murder"))
        assertTrue(ShowIdentity.sameShow("my life is murder", "My Life Is Murder"))
    }

    @Test
    fun `different titles and different years are different shows`() {
        assertFalse(ShowIdentity.sameShow("The Office US S01", "The Office"))
        assertFalse(ShowIdentity.sameShow("Doctor Who (1963)", "Doctor Who (2005)"))
        assertTrue(ShowIdentity.sameShow("Doctor Who (2005)", "Doctor.Who.S01.720p"))
        assertFalse(ShowIdentity.sameShow("", ""))
    }

    @Test
    fun `the year comes from the title part of a name only`() {
        assertEquals("2005", ShowIdentity.year("Doctor.Who.2005.S01E01.720p.mkv"))
        assertEquals("2019", ShowIdentity.year("My Life Is Murder (2019)"))
        assertNull(ShowIdentity.year("Slow.Horses.S02E03.2160p.2022.mkv"))
        assertNull(ShowIdentity.year(release))
    }

    @Test
    fun `a clean folder is told from a release name`() {
        assertTrue(ShowIdentity.isClean("My Life Is Murder (2019)"))
        assertTrue(ShowIdentity.isClean("Slow Horses"))
        assertTrue(ShowIdentity.isClean("Mr. Robot"))
        assertFalse(ShowIdentity.isClean(release))
        assertFalse(ShowIdentity.isClean("Slow.Horses"))
        assertFalse(ShowIdentity.isClean("Agatha Christies Poirot S01-S13"))
        assertFalse(ShowIdentity.isClean("$release (2)"))
    }

    @Test
    fun `folders for a show come clean first and a new folder is named Title (Year)`() {
        val dirs = listOf(release, "My Life Is Murder (2019)", "My Life Is Murder Extras", "Slow Horses")

        assertEquals(
            listOf("My Life Is Murder (2019)", release),
            ShowIdentity.foldersFor("My.Life.Is.Murder.S02E01.720p.WEB.mkv", dirs),
        )
        assertEquals("Doctor Who (2005)", ShowIdentity.folderName("Doctor.Who.2005.S01E01.720p.mkv"))
        assertEquals("My Life Is Murder", ShowIdentity.folderName("My.Life.Is.Murder.S02E01.720p.mkv"))
    }

    @Test
    fun `a split-tagged folder is still the same show as the clean one`() {
        val tagged = ShowIdentity.splitName("My Life Is Murder (2019)", 2)

        assertEquals("My Life Is Murder (2019) [totum-split-2]", tagged)
        assertTrue(ShowIdentity.sameShow(tagged, "My Life Is Murder (2019)"))
        assertFalse(ShowIdentity.isClean(tagged))
    }
}
