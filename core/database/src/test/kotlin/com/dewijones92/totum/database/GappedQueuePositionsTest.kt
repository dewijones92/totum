package com.dewijones92.totum.database

import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GappedQueuePositionsTest {

    private suspend fun storeOver(
        size: Int,
        current: Int = 0,
        dense: Boolean = false,
    ): Pair<RoomQueueStore, FakeQueueDao> {
        val dao = FakeQueueDao()
        RoomQueueStore(dao).replace(QueueSnapshot(queueEntries(size), current))
        if (dense) {
            val rows = dao.table()
            dao.rows.clear()
            rows.forEachIndexed { index, row -> dao.rows += row.copy(position = index.toLong()) }
        }
        dao.resetCounters()
        val store = RoomQueueStore(dao)
        store.load()
        return store to dao
    }

    private fun idsOf(dao: FakeQueueDao) = dao.table().map { it.itemId }

    private fun assertOrderedStrictly(dao: FakeQueueDao) {
        val positions = dao.table().map { it.position }
        assertTrue("positions are strictly increasing", positions.zipWithNext().all { (a, b) -> a < b })
    }

    private fun queue(size: Int, edit: MutableList<QueueEntry>.() -> Unit) =
        queueEntries(size).toMutableList().also(edit)

    @Test
    fun `putting one item next near the cursor of a six thousand row queue writes one row`() = runTest {
        val (store, dao) = storeOver(SIX_THOUSAND, current = 3_000)

        store.save(QueueSnapshot(queue(SIX_THOUSAND) { add(3_001, queueEntry("next")) }, currentIndex = 3_000))

        assertEquals(1, dao.rowsWritten)
        assertEquals(1, dao.rowsInserted)
        assertEquals(0, dao.rowsMoved)
        assertEquals("next", idsOf(dao)[3_001])
        assertEquals(SIX_THOUSAND + 1, dao.rows.size)
        assertOrderedStrictly(dao)
    }

    @Test
    fun `removing one item from the middle writes only the delete`() = runTest {
        val (store, dao) = storeOver(SIX_THOUSAND)

        store.save(QueueSnapshot(queue(SIX_THOUSAND) { removeAt(2_000) }, currentIndex = 0))

        assertEquals(1, dao.rowsWritten)
        assertEquals(1, dao.rowsDeleted)
        assertEquals(0, dao.rowsMoved)
        assertEquals(SIX_THOUSAND - 1, dao.rows.size)
        assertOrderedStrictly(dao)
    }

    @Test
    fun `dragging one item a long way writes one row`() = runTest {
        val (store, dao) = storeOver(SIX_THOUSAND)

        store.save(
            QueueSnapshot(
                queue(SIX_THOUSAND) { add(5_000, removeAt(100)) },
                currentIndex = 0,
            ),
        )

        assertEquals(1, dao.rowsWritten)
        assertEquals(1, dao.rowsMoved)
        assertEquals("q100", idsOf(dao)[5_000])
        assertOrderedStrictly(dao)
    }

    @Test
    fun `swapping two neighbours writes one row`() = runTest {
        val (store, dao) = storeOver(SIX_THOUSAND)

        store.save(
            QueueSnapshot(
                queue(SIX_THOUSAND) { add(11, removeAt(10)) },
                currentIndex = 0,
            ),
        )

        assertEquals(1, dao.rowsWritten)
        assertEquals(listOf("q9", "q11", "q10", "q12"), idsOf(dao).subList(9, 13))
    }

    @Test
    fun `an item put first and an item put last each write one row`() = runTest {
        val (store, dao) = storeOver(SIX_THOUSAND)

        store.save(QueueSnapshot(queue(SIX_THOUSAND) { add(0, queueEntry("first")) }, currentIndex = 1))
        assertEquals(1, dao.rowsWritten)
        dao.resetCounters()
        store.save(
            QueueSnapshot(
                queue(SIX_THOUSAND) {
                    add(0, queueEntry("first"))
                    add(queueEntry("last"))
                },
                currentIndex = 1,
            ),
        )

        assertEquals(1, dao.rowsWritten)
        assertEquals(listOf("first", "q0"), idsOf(dao).take(2))
        assertEquals("last", idsOf(dao).last())
        assertOrderedStrictly(dao)
    }

    @Test
    fun `a run of fifty items put next in one go writes fifty rows`() = runTest {
        val (store, dao) = storeOver(SIX_THOUSAND, current = 10)
        val run = (0 until RUN).map { queueEntry("run$it") }

        store.save(QueueSnapshot(queue(SIX_THOUSAND) { addAll(11, run) }, currentIndex = 10))

        assertEquals(RUN, dao.rowsWritten)
        assertEquals(run.map { it.item.item.id.value }, idsOf(dao).subList(11, 11 + RUN))
        assertOrderedStrictly(dao)
    }

    @Test
    fun `a queue stored with dense positions is renumbered once and then inserts write one row`() = runTest {
        val (store, dao) = storeOver(SIX_THOUSAND, current = 3_000, dense = true)

        store.save(QueueSnapshot(queue(SIX_THOUSAND) { add(3_001, queueEntry("n1")) }, currentIndex = 3_000))
        val firstSave = dao.rowsWritten
        dao.resetCounters()
        store.save(
            QueueSnapshot(
                queue(SIX_THOUSAND) {
                    add(3_001, queueEntry("n1"))
                    add(3_001, queueEntry("n2"))
                },
                currentIndex = 3_000,
            ),
        )

        assertTrue("the dense table has no room, so the first insert respaces it: $firstSave", firstSave > 5_000)
        assertEquals("then every insert finds a gap", 1, dao.rowsWritten)
        assertEquals(listOf("q3000", "n2", "n1", "q3001"), idsOf(dao).subList(3_000, 3_004))
        assertOrderedStrictly(dao)
    }

    @Test
    fun `putting items next at the same place over and over respaces rarely and keeps the order`() = runTest {
        val (store, dao) = storeOver(SIX_THOUSAND, current = 100)
        val inserted = mutableListOf<QueueEntry>()
        var respaces = 0
        var cheapSaves = 0

        repeat(REPEATS) { n ->
            inserted.add(0, queueEntry("same$n"))
            dao.resetCounters()
            store.save(QueueSnapshot(queue(SIX_THOUSAND) { addAll(101, inserted) }, currentIndex = 100))
            if (dao.rowsWritten == 1) cheapSaves++ else respaces++
            assertOrderedStrictly(dao)
        }

        println("dewidebug gapped queue: $REPEATS inserts at one place, $cheapSaves wrote one row, $respaces respaced")
        assertTrue("respaced $respaces times", respaces <= MAX_RESPACES)
        assertEquals(REPEATS - respaces, cheapSaves)
        assertEquals(inserted.map { it.item.item.id.value }, idsOf(dao).subList(101, 101 + REPEATS))
    }

    @Test
    fun `an insert into a gap that has run out respaces the queue and the plan says why`() {
        val stored = (0 until 4).map { row(it, position = it.toLong()) }
        val wanted = listOf(row(0), row(1), row(100), row(2), row(3))

        val plan = QueueRowDiff.plan(stored, wanted)

        assertEquals(1, plan.changes.inserts.size)
        assertTrue(plan.respacedBecause.orEmpty(), plan.respacedBecause?.contains("no room") == true)
        val after = plan.afterwards(listOf(99L))
        assertEquals(listOf("q0", "q1", "q100", "q2", "q3"), after.map { it.itemId })
        assertTrue(after.map { it.position }.zipWithNext().all { (a, b) -> a < b })
    }

    @Test
    fun `an insert into a gap that has room keeps every stored position and says nothing was respaced`() {
        val stored = (0 until 4).map { row(it, position = it * 1_000L) }
        val wanted = listOf(row(0), row(1), row(100), row(2), row(3))

        val plan = QueueRowDiff.plan(stored, wanted)

        assertEquals(null, plan.respacedBecause)
        assertEquals(1, plan.changes.written)
        assertEquals(1_500L, plan.changes.inserts.single().position)
        assertEquals(4, plan.changes.unchanged)
    }

    private fun row(i: Int, position: Long = i.toLong()) = QueueEntity(
        rowId = i + 1L,
        position = position,
        groupId = null,
        groupTitle = null,
        isCurrent = false,
        itemId = "q$i",
        title = "Queued $i",
        author = null,
        thumbnailUrl = null,
        sourceId = "feed",
        contentKind = "TALK",
        playbackType = "PODCAST",
        handle = null,
        mediaUrl = "https://feed.test/q$i.mp3",
    )

    private companion object {
        const val SIX_THOUSAND = 6_000
        const val RUN = 50
        const val REPEATS = 100
        const val MAX_RESPACES = 3
    }
}
