package com.dewijones92.totum.data.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class PlaceHowTest {

    private val logged = mutableListOf<String>()
    private var previous: Diag.Sink? = null

    @Before
    fun capture() {
        previous = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
    }

    @After
    fun restore() {
        Diag.sink = previous ?: Diag.Sink { _, _, _, _ -> }
    }

    private fun item(id: String) = PlayableItem(
        MediaItem(
            MediaItemId(id),
            SourceId("s"),
            id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://x.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun queueOf(vararg ids: String, playing: Int = -1, anchor: String? = null) =
        QueueSnapshot(ids.map { QueueEntry(item(it)) }, playing, anchor?.let(::MediaItemId))

    @Test
    fun `the place says whether it is the playing item, a remembered place, a lost one or none`() {
        assertEquals("the playing item at #1", queueOf("a", "b", "c", playing = 1).placeHow)
        assertEquals("the remembered place b at #1", queueOf("a", "b", "c", anchor = "b").placeHow)
        val lost = queueOf("a", "b", anchor = "gone").placeHow
        assertTrue(lost, "gone is no longer queued" in lost)
        val none = queueOf("a", "b").placeHow
        assertTrue(none, "no place is remembered" in none)
    }

    @Test
    fun `an insert logs where it landed and the place it was measured from, once`() {
        val after = queueOf("a", "b", "c", playing = 1).inserted(listOf(QueueEntry(item("x"))), "play-now x")

        assertEquals(listOf("a", "b", "x", "c"), after.entries.map { it.item.item.id.value })
        val line = logged.single()
        assertTrue(line, line.startsWith("dewidebug placed play-now x: 1 item(s) [x] at #2 of 4"))
        assertTrue(line, "the playing item at #1" in line)
    }

    @Test
    fun `an insert with no action says nothing, so a caller with its own line is not doubled`() {
        queueOf("a", "b").inserted(listOf(QueueEntry(item("x"))))

        assertTrue(logged.toString(), logged.isEmpty())
    }
}
