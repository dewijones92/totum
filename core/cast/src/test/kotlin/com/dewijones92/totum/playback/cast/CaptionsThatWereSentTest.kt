package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.playback.cast.control.FileKind
import com.dewijones92.totum.playback.cast.control.Takes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class CaptionsThatWereSentTest {

    private val offered = listOf("en", "cy").map { CastSubtitleSource("https://example.com/$it.vtt", it, it) }

    @Test
    fun `another language it has is another caption, and one it does not have is none`() {
        val given = CaptionsGiven(offered, "en")

        assertEquals(0, given.shown)
        assertEquals(1, given.shownFor("cy"))
        assertNull(given.shownFor(null))
        assertNull(given.shownFor("fr"))
    }

    @Test
    fun `beside an original those of the newest sending count, in whatever order the two are kept`() {
        for (tokens in listOf(listOf("a", "b"), listOf("b", "a"))) {
            val originals = OriginalCasts(noSource, lookMs = 1_000, later = { _, _ -> }, now = { 0 }) { _, _ -> }

            originals.give(film("en"), owner = "TV", tokens.first())
            assertEquals("$tokens", 0, originals.captionsOf("film")?.shown)
            originals.give(film("cy"), owner = "TV", tokens.last())
            assertEquals("$tokens", 1, originals.captionsOf("film")?.shown)
            originals.give(film(null), owner = "TV", "c")
            assertNull("$tokens", originals.captionsOf("film")!!.shown)
            assertNull("not of another item", originals.captionsOf("another"))
        }
    }

    private val noSource = { _: String, _: String? -> error("nothing is fetched here") }

    private fun film(language: String?) = Look.Whole(
        CastItem("film", "/film.mp4", subtitles = offered, defaultSubtitleLanguage = language),
        base = "http://pi:8765",
        address = "/film.mp4",
        file = object : WholeFile {
            override val bytes = 1L
            override val saidType = null
            override fun read(span: ByteSpan) = byteArrayOf(0)
            override fun from(first: Long, length: Long) = ByteArrayInputStream(byteArrayOf(0))
        },
        kind = FileKind("video/mp4"),
        cutUp = Takes.NOT_SAID,
        type = "video/mp4",
        unless = null,
        readsSubtitlesBeside = Takes.NOT_SAID,
    )
}
