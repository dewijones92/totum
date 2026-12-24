package com.dewijones92.totum.data.radio

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.innertube.music.MusicSong
import org.junit.Assert.assertEquals
import org.junit.Test

class RadioMixTest {

    private fun song(id: String) = MusicSong(
        id,
        "song $id",
        artist = null,
        album = null,
        durationSeconds = null,
        thumbnailUrl = null,
        watchUrl = HttpUrl.of("https://www.youtube.com/watch?v=$id"),
    )

    @Test
    fun `each seed's radio takes turns, its own seed first, with no song twice`() {
        val mixed = interleaveRadios(
            listOf(
                listOf(song("a"), song("a1"), song("shared"), song("a2")),
                listOf(song("b"), song("shared"), song("b1")),
                listOf(song("c")),
            ),
        )

        assertEquals(listOf("a", "b", "c", "a1", "shared", "b1", "a2"), mixed.map { it.videoId })
    }

    private fun by(artist: String?, id: String) = song(id).copy(artist = artist)

    @Test
    fun `six songs by one artist keep three, in the order they came, and say what was cut`() {
        val batch = (1..6).map { by("Busy Band", "b$it") } + by("Other", "o1")

        val capped = capPerArtist(batch, exempt = emptySet())

        assertEquals(listOf("b1", "b2", "b3", "o1"), capped.kept.map { it.videoId })
        assertEquals(listOf("Busy Band" to 3), capped.cut)
    }

    @Test
    fun `the seed's own artist is exempt`() {
        val batch = (1..6).map { by("Seed Singer", "s$it") }

        val capped = capPerArtist(batch, exempt = setOf("seed singer"))

        assertEquals(6, capped.kept.size)
        assertEquals(emptyList<Pair<String, Int>>(), capped.cut)
    }

    @Test
    fun `an artist is the same artist whatever the case or the spaces`() {
        val batch = listOf("Busy", " busy", "BUSY ", "Busy", "busy").mapIndexed { i, a -> by(a, "x$i") }

        assertEquals(3, capPerArtist(batch, emptySet()).kept.size)
    }

    @Test
    fun `songs with no credited artist are never capped`() {
        val batch = (1..6).map { by(null, "n$it") } + (1..4).map { by("  ", "m$it") }

        assertEquals(10, capPerArtist(batch, emptySet()).kept.size)
    }

    @Test
    fun `a batch of varied artists is left alone`() {
        val batch = (1..9).map { by("Artist $it", "v$it") }

        assertEquals(batch, capPerArtist(batch, emptySet()).kept)
    }

    @Test
    fun `the seed's artist is the artist of the seed song if it is in the batch, else of the first song`() {
        val batch = listOf(by("First", "f"), by("Seed Singer", "seed"), by("Third", "t"))

        assertEquals(setOf("seed singer"), seedArtists(batch, "seed"))
        assertEquals(setOf("first"), seedArtists(batch, "not-there"))
        assertEquals(setOf("first"), seedArtists(batch, null))
        assertEquals(emptySet<String>(), seedArtists(listOf(by(null, "q")), "q"))
        assertEquals(emptySet<String>(), seedArtists(emptyList(), "q"))
    }

    @Test
    fun `the mix is named by its first songs`() {
        assertEquals("One & Two", mixTitle(listOf("One", "Two")))
        assertEquals("One, Two + 2 more", mixTitle(listOf("One", "Two", "Three", "Four")))
    }
}
