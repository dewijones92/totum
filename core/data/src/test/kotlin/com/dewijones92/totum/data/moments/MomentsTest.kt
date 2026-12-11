package com.dewijones92.totum.data.moments

import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MomentsTest {

    @get:Rule val folder = TemporaryFolder()

    private var now = 1_000L
    private var next = 0

    private fun moments(store: MomentStore = InMemoryMomentStore()) = Moments(store, { now }, { "m${next++}" })

    private fun item(id: String, title: String = "Title $id") =
        MediaItem(MediaItemId(id), SourceId("ch"), title, publishedAt = null, duration = null)

    @Test
    fun `a saved moment keeps the item, the position and the label`() {
        val held = moments()

        val saved = held.save(item("ep1"), 754_000, "Moment at 12:34", "the player")

        assertTrue(saved is MomentSaved.Added)
        val moment = held.of(MediaItemId("ep1")).single()
        assertEquals(754_000L, moment.positionMs)
        assertEquals("Moment at 12:34", moment.label)
        assertEquals("Title ep1", moment.title)
        assertEquals(1_000L, moment.savedAtMs)
    }

    @Test
    fun `an item's moments come back in the order they happen in the item`() {
        val held = moments()
        held.save(item("ep1"), 600_000, "late", "test")
        held.save(item("ep1"), 60_000, "early", "test")
        held.save(item("ep2"), 1_000, "elsewhere", "test")

        assertEquals(listOf("early", "late"), held.of(MediaItemId("ep1")).map { it.label })
    }

    @Test
    fun `a second tap at about the same place is not a second moment`() {
        val held = moments()
        held.save(item("ep1"), 100_000, "first", "the notification")

        val again = held.save(item("ep1"), 101_500, "second", "the notification")

        assertTrue(again is MomentSaved.AlreadyHeld)
        assertEquals("first", again.moment.label)
        assertEquals(1, held.all.value.size)
    }

    @Test
    fun `the watch address and the bare id of one video hold the same moments`() {
        val held = moments()
        held.save(item("https://www.youtube.com/watch?v=abcdefghijk"), 5_000, "x", "test")

        assertEquals(1, held.of(MediaItemId("abcdefghijk")).size)
    }

    @Test
    fun `a negative position is kept at the start`() {
        val held = moments()

        held.save(item("ep1"), -50, "x", "test")

        assertEquals(0L, held.of(MediaItemId("ep1")).single().positionMs)
    }

    @Test
    fun `a blank label falls back to a plain one`() {
        val held = moments()

        held.save(item("ep1"), 1_000, "  ", "test")

        assertEquals("Moment", held.of(MediaItemId("ep1")).single().label)
    }

    @Test
    fun `renaming and removing change what is kept and what is stored`() {
        val store = InMemoryMomentStore()
        val held = moments(store)
        val id = held.save(item("ep1"), 1_000, "old", "test").moment.id

        held.rename(id, "  the good bit ", "test")
        assertEquals("the good bit", store.load().single().label)
        held.rename(id, "   ", "test")
        assertEquals("a blank rename changes nothing", "the good bit", store.load().single().label)

        assertNotNull(held.remove(id, "test"))
        assertNull(held.remove(id, "test"))
        assertEquals(emptyList<Moment>(), store.load())
    }

    @Test
    fun `an undone removal puts the moment back once`() {
        val held = moments()
        val gone = held.remove(held.save(item("ep1"), 1_000, "x", "test").moment.id, "test")!!

        held.restore(gone, "undo")
        held.restore(gone, "undo")

        assertEquals(1, held.all.value.size)
    }

    @Test
    fun `moments survive a restart through the file`() {
        val file = folder.newFile("moments.json")
        moments(FileMomentStore(file)).save(item("ep1"), 42_000, "kept", "test")

        val reopened = moments(FileMomentStore(file))

        assertEquals("kept", reopened.of(MediaItemId("ep1")).single().label)
    }

    @Test
    fun `an unreadable file starts afresh rather than failing`() {
        val file = folder.newFile("moments.json")
        file.writeText("not json")

        assertEquals(emptyList<Moment>(), moments(FileMomentStore(file)).all.value)
    }

    @Test
    fun `a backup puts back only the moments that are missing`() {
        val held = moments()
        held.save(item("ep1"), 1_000, "here", "test")
        val backup = held.encode()
        val fresh = moments()
        fresh.save(item("ep2"), 2_000, "new", "test")

        assertEquals(1, fresh.mergeMissing(Moments.decode(backup)))
        assertEquals(0, fresh.mergeMissing(Moments.decode(backup)))
        assertEquals(2, fresh.all.value.size)
    }
}
