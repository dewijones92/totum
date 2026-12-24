package com.dewijones92.totum.data.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SongVersionsTest {

    private fun assertSameSong(title: String, artist: String, vararg versions: String) = versions.forEach {
        assertEquals(it, songKey(title, artist), songKey(it, artist))
    }

    private fun assertAllDifferent(artist: String, vararg titles: String) =
        assertEquals(titles.toList(), titles.distinctBy { songKey(it, artist) })

    @Test
    fun `versions of a song by the same lead artist are one song`() {
        assertSameSong(
            "Mi Chico",
            "DJ Goja",
            "Mi Chico (Sped Up)",
            "MI CHICO sped up",
            "Mi Chico (Dance Tutorial Version)",
            "Mi Chico (Official - Jason Derulo x Melody)",
            "Mi Chico [Slowed + Reverb]",
            "Mi Chico (feat. Melody) [Live]",
        )
        assertSameSong(
            "You And I",
            "Arctic Monkeys",
            "Arctic Monkeys feat. Richard Hawley - You And I (Official Video)",
            "You and I - Remastered 2009",
            "You & I (2009 Remaster)",
            "You And I - Live at the Village",
            "You And I Official Lyric Video",
        )
        assertEquals(songKey("Dai Dai", "Shakira"), songKey("Dai Dai", "Shakira & Burna Boy"))
        assertEquals(songKey("Don't Stop", "Band"), songKey("Don\u2019t Stop", "Band"))
        assertEquals(songKey("Gymnop\u00e9die No. 1", "Erik Satie"), songKey("Gymnopedie No.1", "Erik Satie"))
    }

    @Test
    fun `a cover by another artist is another song, and with no artist nothing is known`() {
        assertNotEquals(songKey("Djadja", "Aya Nakamura"), songKey("Djadja", "Marla Malvins"))
        assertNull(songKey("Djadja", null))
        assertNull(songKey("Djadja", " "))
    }

    @Test
    fun `numbers, keys and the words of a title that only look like a version stay`() {
        assertAllDifferent("Someone", "song 1", "song 2", "song 12", "song", "1999", "1989")
        assertAllDifferent("Someone", "Prelude in C Minor", "Prelude in C# Minor", "Prelude in C Major")
        assertAllDifferent("Someone", "Live Forever", "Forever", "Long Live", "Video Games", "Games")
        assertAllDifferent("Someone", "Taylor Swift - Long Live", "Taylor Swift - Love Story")
        assertAllDifferent("Taylor Swift", "Taylor Swift - Long Live", "Taylor Swift - Love Story")
    }

    @Test
    fun `a title that is only a version word, only signs or not Latin never comes to nothing`() {
        val titles = arrayOf(
            "Live", "Remix", "(Official Video)", "Official Audio", "Remastered", "?", "!", "...",
            "命の名前", "人生のメリーゴーランド", "ガ", "カ", "Группа крови", "حبيبي",
        )

        assertAllDifferent("Someone", *titles)
        titles.forEach { assertTrue(it, songKey(it, "Someone")!!.substringAfter("|").isNotBlank()) }
    }
}
