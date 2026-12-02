package com.dewijones92.totum.database

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException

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

    private class FakeQueueDao(initial: List<QueueEntity>) : QueueDao {
        val rows = initial.toMutableList()
        var replaceAllCalls = 0
        var failAll = false

        override suspend fun all(): List<QueueEntity> {
            if (failAll) throw IOException("sqlite busy")
            return rows.toList()
        }

        override suspend fun replaceAll(entries: List<QueueEntity>) {
            replaceAllCalls++
            deleteAll()
            insertAll(entries)
        }

        override suspend fun deleteAll() {
            rows.clear()
        }

        override suspend fun insertAll(entries: List<QueueEntity>) {
            rows.addAll(entries)
        }
    }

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

        assertEquals(1, dao.replaceAllCalls)
        assertEquals(1, dao.rows.size)
        assertEquals("only-one", dao.rows.single().itemId)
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
