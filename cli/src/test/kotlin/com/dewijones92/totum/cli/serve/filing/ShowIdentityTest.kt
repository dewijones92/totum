package com.dewijones92.totum.cli.serve.filing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowIdentityTest {

    private val release = "My.Lamp.Is.Mended.S01.COMPLETE.720p.BluRay.x264-GalaxyTV[TGx]"

    @Test
    fun `a release folder and a clean folder are the same show`() {
        assertTrue(ShowIdentity.sameShow(release, "My Lamp Is Mended (2019)"))
        assertTrue(ShowIdentity.sameShow("My.Lamp.Is.Mended.S02E01.720p.WEB.mkv", release))
        assertTrue(ShowIdentity.sameShow("$release (2)", "My Lamp Is Mended"))
        assertTrue(ShowIdentity.sameShow("my lamp is mended", "My Lamp Is Mended"))
    }

    @Test
    fun `different titles and different years are different shows`() {
        assertFalse(ShowIdentity.sameShow("The Osprey US S01", "The Osprey"))
        assertFalse(ShowIdentity.sameShow("Doctor Owl (1963)", "Doctor Owl (2005)"))
        assertTrue(ShowIdentity.sameShow("Doctor Owl (2005)", "Doctor.Owl.S01.720p"))
        assertFalse(ShowIdentity.sameShow("", ""))
    }

    @Test
    fun `the year comes from the title part of a name only`() {
        assertEquals("2005", ShowIdentity.year("Doctor.Owl.2005.S01E01.720p.mkv"))
        assertEquals("2019", ShowIdentity.year("My Lamp Is Mended (2019)"))
        assertNull(ShowIdentity.year("Slow.Otters.S02E03.2160p.2022.mkv"))
        assertNull(ShowIdentity.year(release))
    }

    @Test
    fun `a clean folder is told from a release name`() {
        assertTrue(ShowIdentity.isClean("My Lamp Is Mended (2019)"))
        assertTrue(ShowIdentity.isClean("Slow Otters"))
        assertTrue(ShowIdentity.isClean("Mr. Robot"))
        assertFalse(ShowIdentity.isClean(release))
        assertFalse(ShowIdentity.isClean("Slow.Otters"))
        assertFalse(ShowIdentity.isClean("Agneta Crispins Pellew S01-S13"))
        assertFalse(ShowIdentity.isClean("$release (2)"))
    }

    @Test
    fun `folders for a show come clean first and a new folder is named Title (Year)`() {
        val dirs = listOf(release, "My Lamp Is Mended (2019)", "My Lamp Is Mended Extras", "Slow Otters")

        assertEquals(
            listOf("My Lamp Is Mended (2019)", release),
            ShowIdentity.foldersFor("My.Lamp.Is.Mended.S02E01.720p.WEB.mkv", dirs),
        )
        assertEquals("Doctor Owl (2005)", ShowIdentity.folderName("Doctor.Owl.2005.S01E01.720p.mkv"))
        assertEquals("My Lamp Is Mended", ShowIdentity.folderName("My.Lamp.Is.Mended.S02E01.720p.mkv"))
    }

    @Test
    fun `a split-tagged folder is still the same show as the clean one`() {
        val tagged = ShowIdentity.splitName("My Lamp Is Mended (2019)", 2)

        assertEquals("My Lamp Is Mended (2019) [totum-split-2]", tagged)
        assertTrue(ShowIdentity.sameShow(tagged, "My Lamp Is Mended (2019)"))
        assertFalse(ShowIdentity.isClean(tagged))
    }
}
