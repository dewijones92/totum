package com.dewijones92.totum.data.loudness

import com.dewijones92.totum.common.StatedLoudness
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.heldFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class KeptSongLoudnessTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val file by lazy { File(folder.root, "song-loudness.txt") }

    private fun said(lufs: Double) = listOf(StatedLoudness(lufs, null))

    private fun item(id: String, kind: MediaContentKind) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("test"),
        title = "A made-up song",
        publishedAt = null,
        duration = null,
        contentKind = kind,
    )

    @Test
    fun `a level survives a restart, and is found by the id and by the link`() {
        KeptSongLoudness(file).learned("aaaaaaaaaaa", said(-22.4), "a test")

        val again = KeptSongLoudness(file)
        assertEquals(-22.4, again.of(MediaItemId("aaaaaaaaaaa"))!!, 0.0)
        assertEquals(-22.4, again.of(MediaItemId("https://www.youtube.com/watch?v=aaaaaaaaaaa"))!!, 0.0)
        assertNull(again.of(MediaItemId("bbbbbbbbbbb")))
    }

    @Test
    fun `an answer that says nothing, or two things, leaves what was known`() {
        val kept = KeptSongLoudness(file)
        kept.learned("aaaaaaaaaaa", said(-22.4), "a test")
        kept.learned("aaaaaaaaaaa", emptyList(), "a test")
        kept.learned("aaaaaaaaaaa", said(-22.4) + said(-12.0), "a test")
        assertEquals(-22.4, kept.of(MediaItemId("aaaaaaaaaaa"))!!, 0.0)
    }

    @Test
    fun `only so many are kept, and the oldest go first`() {
        val kept = KeptSongLoudness(file, keep = 2)
        listOf("a", "b", "c").forEach { kept.learned(it, said(-20.0), "a test") }

        val again = KeptSongLoudness(file)
        assertNull(again.of(MediaItemId("a")))
        assertEquals(-20.0, again.of(MediaItemId("c"))!!, 0.0)
    }

    @Test
    fun `a broken line does not cost the others`() {
        file.writeText("nonsense\nx\tnot a number\ngood\t-19.5\n")
        assertEquals(-19.5, KeptSongLoudness(file).of(MediaItemId("good"))!!, 0.0)
    }

    @Test
    fun `only music is held at one level`() {
        val kept = KeptSongLoudness(file)
        kept.learned("a", said(-20.0), "a test")
        for (kind in MediaContentKind.entries) {
            val expected = if (kind == MediaContentKind.MUSIC) -20.0 else null
            assertEquals("$kind", expected, kept.heldFor(item("a", kind)))
        }
    }
}
