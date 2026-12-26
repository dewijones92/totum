package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.targets.toTargetEntry
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TidyUndoStoreTest {

    @get:Rule val folder = TemporaryFolder()

    private var now = 10_000_000L

    private fun held(id: String, index: Int, group: QueueGroup? = null) = TidyUndoStore.Held(
        index,
        QueueEntry(
            PlayableItem(
                MediaItem(
                    MediaItemId(id),
                    SourceId("feed"),
                    "Episode $id",
                    publishedAt = null,
                    duration = null,
                    mediaUrl = HttpUrl.of("https://feeds.example.com/$id.mp3"),
                ),
                PlayHandle.Podcast(),
            ),
            group,
        ).toTargetEntry(),
    )

    @Test
    fun `a held batch is taken once, inside its window, and then it is gone`() {
        val store = TidyUndoStore(null, { now }, windowMs = 1_000)
        store.hold(listOf(held("a", 3), held("b", 7)))

        now += 999
        val taken = store.take("test")

        assertEquals(listOf(3, 7), taken?.held?.map { it.index })
        assertNull(store.take("again"))
    }

    @Test
    fun `a batch exactly as old as the window can still be taken and one a moment older cannot`() {
        val onTheLine = TidyUndoStore(null, { now }, windowMs = 1_000)
        onTheLine.hold(listOf(held("a", 0)))
        now += 1_000
        assertNotNull(onTheLine.take("on the line"))

        val past = TidyUndoStore(null, { now }, windowMs = 1_000)
        past.hold(listOf(held("a", 0)))
        now += 1_001
        assertNull(past.take("past"))
    }

    @Test
    fun `a batch taken past its window is also forgotten, not kept for another try`() {
        val store = TidyUndoStore(null, { now }, windowMs = 1_000)
        store.hold(listOf(held("a", 0)))
        now += 5_000
        assertNull(store.take("late"))

        now -= 5_000
        assertNull(store.take("early again"))
    }

    @Test
    fun `a newer batch replaces an older one`() {
        val store = TidyUndoStore(null, { now })
        store.hold(listOf(held("old", 0)))
        store.hold(listOf(held("new", 1)))

        assertEquals(listOf("new"), store.take("test")?.held?.map { it.entry.item.itemId })
    }

    @Test
    fun `a batch survives the process because it is written to its file`() {
        val file = folder.newFile("queue-tidy-undo.json")
        TidyUndoStore(file, { now }).hold(listOf(held("a", 4, QueueGroup("g", "Pond Show"))))

        val reopened = TidyUndoStore(file, { now + 60_000 }).take("after a restart")

        assertEquals(listOf(4), reopened?.held?.map { it.index })
        assertEquals("g", reopened?.held?.single()?.entry?.groupId)
        assertFalse(file.exists())
    }

    @Test
    fun `a dismissed batch is forgotten, in memory and on disk`() {
        val file = folder.newFile("queue-tidy-undo.json")
        val store = TidyUndoStore(file, { now })
        store.hold(listOf(held("a", 0)))
        assertTrue(file.exists())

        store.clear("swiped away")

        assertFalse(file.exists())
        assertNull(TidyUndoStore(file, { now }).take("after"))
        assertNull(store.take("after"))
    }

    @Test
    fun `an unreadable file holds nothing instead of failing`() {
        val file = folder.newFile("queue-tidy-undo.json")
        file.writeText("{ not json")

        assertNull(TidyUndoStore(file, { now }).take("test"))
    }

    @Test
    fun `downloads to free are not due until the window has run, then they are taken once`() {
        val store = TidyUndoStore(null, { now }, windowMs = 1_000)
        store.hold(emptyList(), listOf(TidyUndoStore.Freeing("a", 10), TidyUndoStore.Freeing("b", 20)))

        now += 999
        assertNull(store.takeDue("early"))
        now += 1
        val due = store.takeDue("on time")

        assertEquals(listOf("a", "b"), due?.freeing?.map { it.id })
        assertNull(store.takeDue("again"))
    }

    @Test
    fun `an undo takes the downloads to free with it, so they are kept`() {
        val store = TidyUndoStore(null, { now }, windowMs = 1_000)
        store.hold(listOf(held("a", 0)), listOf(TidyUndoStore.Freeing("x", 10)))

        assertEquals(1, store.take("undo")?.freeing?.size)
        now += 5_000
        assertNull(store.takeDue("later"))
    }

    @Test
    fun `a dismissed notice cannot be undone but its downloads are still freed when due`() {
        val store = TidyUndoStore(null, { now }, windowMs = 1_000)
        store.hold(listOf(held("a", 0)), listOf(TidyUndoStore.Freeing("x", 10)))

        store.dismiss("swiped")

        assertNull(store.take("undo after dismissal"))
        now += 1_000
        assertEquals(listOf("x"), store.takeDue("window")?.freeing?.map { it.id })
    }

    @Test
    fun `a dismissed notice with nothing to free forgets everything, as before`() {
        val file = folder.newFile("queue-tidy-undo.json")
        val store = TidyUndoStore(file, { now })
        store.hold(listOf(held("a", 0)))

        store.dismiss("swiped")

        assertFalse(file.exists())
        assertNull(store.take("after"))
    }

    @Test
    fun `downloads to free survive the process in the file`() {
        val file = folder.newFile("queue-tidy-undo.json")
        TidyUndoStore(file, { now }, windowMs = 1_000).hold(emptyList(), listOf(TidyUndoStore.Freeing("x", 7)))
        TidyUndoStore(file, { now }, windowMs = 1_000).also { it.dismiss("swiped") }

        val reopened = TidyUndoStore(file, { now + 1_000 }, windowMs = 1_000).takeDue("after a restart")

        assertEquals(listOf(TidyUndoStore.Freeing("x", 7)), reopened?.freeing)
    }

    @Test
    fun `a file written before downloads could be freed still reads`() {
        val file = folder.newFile("queue-tidy-undo.json")
        TidyUndoStore(file, { now }).hold(listOf(held("a", 4)))
        val text = file.readText()
        assertFalse(text, "freeing" in text && "\"freeing\":[{" in text)

        assertEquals(listOf(4), TidyUndoStore(file, { now }).take("test")?.held?.map { it.index })
    }

    @Test
    fun `nothing held means nothing to take`() {
        assertNull(TidyUndoStore(null, { now }).take("test"))
    }
}
