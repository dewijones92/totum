package com.dewijones92.totum.ui.ask

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.ask.tasteOf
import com.dewijones92.totum.domain.MediaSource
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.stats.ListenKind
import com.dewijones92.totum.stats.StatEvent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AskTasteTest {

    private val day = 24L * 60 * 60 * 1000
    private val now = 400 * day
    private fun channel(title: String) =
        MediaSource.VideoChannel(SourceId(title), title, HttpUrl.of("https://www.youtube.com/@x"), null)
    private fun show(title: String) =
        MediaSource.PodcastFeed(SourceId(title), title, HttpUrl.of("https://example.com/feed"))
    private fun listen(title: String, author: String?, kind: ListenKind, heardMs: Long, daysAgo: Long = 1) =
        StatEvent.Listen(now - daysAgo * day, "p", "i", title, author = author, kind = kind, heardMs = heardMs)

    @Test
    fun `taste splits channels from shows and ranks what was heard most lately`() {
        val taste = tasteOf(
            listOf(channel("Bare and Buoyant"), show("The Rest Is Potatoes")),
            artists = listOf("Jaxon 5"),
            albums = listOf("ABC"),
            listens = listOf(
                listen("ABC", "Jaxon 5", ListenKind.MUSIC, 1_000),
                listen("September", "Earth, Wine & Firs", ListenKind.MUSIC, 9_000),
                listen("Ep 1", "Pond Show", ListenKind.VIDEO, 5_000),
                listen("Ep 2", "Pond Show", ListenKind.VIDEO, 5_000),
                listen("Old", "Forgotten", ListenKind.PODCAST, 99_000, daysAgo = 200),
                listen("Week", "Rest Is Potatoes", ListenKind.PODCAST, 6_000),
            ),
            now = now,
        )
        assertEquals(listOf("Bare and Buoyant"), taste.channels)
        assertEquals(listOf("The Rest Is Potatoes"), taste.shows)
        assertEquals(listOf("September — Earth, Wine & Firs", "ABC — Jaxon 5"), taste.songs)
        assertEquals(listOf("Pond Show", "Rest Is Potatoes"), taste.played)
    }

    @Test
    fun `a channel is found by its name whatever the spacing and case, the exact one first`() {
        val sources = listOf(channel("Bare and Buoyant Extra"), channel("Bare and Buoyant"), show("Ben"))
        assertEquals("Bare and Buoyant", sourceNamed("bareandbuoyant", sources)?.title)
        assertEquals("Bare and Buoyant Extra", sourceNamed("Bare & Buoyant Extra", sources)?.title)
        assertEquals("Bare and Buoyant", sourceNamed("Bare and Buoyant", sources)?.title)
        assertNull(sourceNamed("Someone else", sources))
    }

    @Test
    fun `a channel that could not be read is not one with nothing new`() = runTest {
        val followed = listOf(channel("Bare and Buoyant"))

        assertNull(AskLatest({ followed }, { null }).find("Bare and Buoyant"))
        assertEquals(emptyList<Any>(), AskLatest({ followed }, { emptyList() }).find("Bare and Buoyant"))
        assertEquals(emptyList<Any>(), AskLatest({ followed }, { null }).find("Someone else"))
    }
}
