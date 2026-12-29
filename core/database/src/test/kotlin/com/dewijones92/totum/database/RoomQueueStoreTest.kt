package com.dewijones92.totum.database

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RoomQueueStoreTest {

    private val logged = mutableListOf<String>()
    private var previousSink: Diag.Sink? = null

    @Before
    fun captureLog() {
        previousSink = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "queue") logged += message }
    }

    @After
    fun restoreLog() {
        Diag.sink = previousSink ?: Diag.Sink { _, _, _, _ -> }
    }

    private fun entity(i: Int) = QueueEntity(
        position = i.toLong(),
        groupId = null,
        groupTitle = null,
        isCurrent = i == 0,
        itemId = "q$i",
        title = "Queued $i",
        author = "Author",
        thumbnailUrl = null,
        sourceId = "feed",
        contentKind = "TALK",
        playbackType = "PODCAST",
        handle = null,
        mediaUrl = "https://feed.test/q$i.mp3",
    )

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("feed"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    @Test
    fun `save before load is refused and leaves stored rows untouched`() = runTest {
        val dao = FakeQueueDao((0 until 50).map(::entity))
        val store = RoomQueueStore(dao)

        store.save(QueueSnapshot(listOf(QueueEntry(item("only-one"))), currentIndex = 0))

        assertEquals(0, dao.replaceAllCalls)
        assertEquals(50, dao.rows.size)
        assertTrue(logged.joinToString("\n"), logged.any { "dewidebug" in it && "refused to save" in it })
    }

    @Test
    fun `a row from before shorts were told by their title is one when it is read`() = runTest {
        val watch = "https://www.youtube.com/watch?v=abcdefghijk"
        fun row(at: Int, title: String, lengthMs: Long?) = entity(at).copy(
            title = title,
            contentKind = "STANDARD",
            playbackType = "VIDEO",
            handle = watch,
            mediaUrl = watch,
            durationMs = lengthMs,
        )
        val stored = listOf(row(0, "Tin boats #shorts", 40_000), row(1, "Tin boats", 40_000), row(2, "#shorts", null))

        val read = RoomQueueStore(FakeQueueDao(stored)).load().entries.map { it.item.item.contentKind }

        assertEquals(listOf(MediaContentKind.SHORT, MediaContentKind.STANDARD, MediaContentKind.STANDARD), read)
    }

    @Test
    fun `save after a failed load is still refused`() = runTest {
        val dao = FakeQueueDao((0 until 50).map(::entity)).apply { failAll = true }
        val store = RoomQueueStore(dao)

        runCatching { store.load() }
        store.save(QueueSnapshot(emptyList()))

        assertEquals(0, dao.replaceAllCalls)
        assertEquals(50, dao.rows.size)
        assertTrue(logged.joinToString("\n"), logged.any { "dewidebug" in it && "refused to save" in it })
    }

    @Test
    fun `save after a successful load persists normally`() = runTest {
        val dao = FakeQueueDao((0 until 50).map(::entity))
        val store = RoomQueueStore(dao)

        val loaded = store.load()
        assertEquals(50, loaded.entries.size)

        store.save(QueueSnapshot(listOf(QueueEntry(item("only-one"))), currentIndex = 0))

        assertEquals(1, dao.rows.size)
        assertEquals("only-one", dao.rows.single().itemId)
        assertEquals("the 50 old rows go and the one new row comes", 51, dao.rowsWritten)
    }

    @Test
    fun `a save that lands while load is reading the table does not leave the store believing a stale table`() =
        runTest {
            val dao = FakeQueueDao()
            val store = RoomQueueStore(dao)
            store.replace(QueueSnapshot(listOf("q0", "q1", "q2").map { QueueEntry(item(it)) }, currentIndex = 0))
            store.load()
            var concurrentSave: Job? = null
            dao.afterRead = {
                concurrentSave = launch { store.save(QueueSnapshot(listOf(QueueEntry(item("q1"))), currentIndex = 0)) }
                yield()
            }

            store.load()
            dao.afterRead = null
            concurrentSave!!.join()
            store.save(QueueSnapshot(listOf("q0", "q1", "q2").map { QueueEntry(item(it)) }, currentIndex = 0))

            assertEquals(listOf("q0", "q1", "q2"), dao.table().map { it.itemId })
        }

    @Test
    fun `replace writes from backup before load without unlocking ordinary save`() = runTest {
        val dao = FakeQueueDao((0 until 50).map(::entity))
        val store = RoomQueueStore(dao)

        store.replace(QueueSnapshot(listOf(QueueEntry(item("from-backup"))), currentIndex = 0))
        assertEquals(1, dao.replaceAllCalls)
        assertEquals(listOf("from-backup"), dao.rows.map { it.itemId })

        store.save(QueueSnapshot(emptyList()))
        assertEquals(1, dao.replaceAllCalls)
        assertEquals(listOf("from-backup"), dao.rows.map { it.itemId })
    }
}
