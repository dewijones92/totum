package com.dewijones92.totum.database

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.random.Random

class QueueSavesOnlyWhatChangedTest {

    private fun entry(id: String, title: String = "Queued $id", group: QueueGroup? = null, at: Long? = null) =
        QueueEntry(
            PlayableItem(
                MediaItem(
                    id = MediaItemId(id),
                    sourceId = SourceId("feed"),
                    title = title,
                    publishedAt = null,
                    duration = null,
                    mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
                ),
                PlayHandle.Podcast(),
            ),
            group,
            at?.let(Instant::ofEpochMilli),
        )

    private fun queueOf(size: Int) = (0 until size).map { entry("q$it") }

    private suspend fun loadedWith(size: Int, current: Int = 0): Pair<RoomQueueStore, FakeQueueDao> {
        val dao = FakeQueueDao()
        val seeding = RoomQueueStore(dao)
        seeding.replace(QueueSnapshot(queueOf(size), current))
        dao.resetCounters()
        val store = RoomQueueStore(dao)
        store.load()
        return store to dao
    }

    private fun withoutIds(table: List<QueueEntity>) = table.map { it.copy(rowId = 0) }

    @Test
    fun `moving the cursor on a six thousand row queue writes two rows, not twelve thousand`() = runTest {
        val (store, dao) = loadedWith(SIX_THOUSAND, current = 0)

        store.save(QueueSnapshot(queueOf(SIX_THOUSAND), currentIndex = 1))

        assertEquals(2, dao.rowsWritten)
        assertEquals(0, dao.replaceAllCalls)
        assertEquals(1, dao.table().single { it.isCurrent }.position)
    }

    @Test
    fun `adding one entry at the end writes one row`() = runTest {
        val (store, dao) = loadedWith(SIX_THOUSAND)

        store.save(QueueSnapshot(queueOf(SIX_THOUSAND + 1), currentIndex = 0))

        assertEquals(1, dao.rowsWritten)
        assertEquals(SIX_THOUSAND + 1, dao.rows.size)
    }

    @Test
    fun `removing the last entry writes one row`() = runTest {
        val (store, dao) = loadedWith(SIX_THOUSAND)

        store.save(QueueSnapshot(queueOf(SIX_THOUSAND - 1), currentIndex = 0))

        assertEquals(1, dao.rowsWritten)
        assertEquals(SIX_THOUSAND - 1, dao.rows.size)
    }

    @Test
    fun `saving what is already stored writes nothing`() = runTest {
        val (store, dao) = loadedWith(SIX_THOUSAND)

        store.save(QueueSnapshot(queueOf(SIX_THOUSAND), currentIndex = 0))

        assertEquals(0, dao.rowsWritten)
        assertEquals(0, dao.applyChangesCalls)
    }

    @Test
    fun `changing one entry's text writes that one row`() = runTest {
        val (store, dao) = loadedWith(SIX_THOUSAND)
        val edited = queueOf(SIX_THOUSAND).toMutableList().also { it[2_500] = entry("q2500", title = "Renamed") }

        store.save(QueueSnapshot(edited, currentIndex = 0))

        assertEquals(1, dao.rowsUpdated)
        assertEquals(1, dao.rowsWritten)
        assertEquals("Renamed", dao.table()[2_500].title)
    }

    @Test
    fun `an insert or removal in the middle rewrites only the positions after it, as a position and nothing more`() =
        runTest {
            val (store, dao) = loadedWith(SIX_THOUSAND)
            val middle = SIX_THOUSAND / 2

            store.save(QueueSnapshot(queueOf(SIX_THOUSAND).toMutableList().also { it.removeAt(middle) }, 0))

            assertEquals(
                "one delete and one position for each row after it",
                1 + SIX_THOUSAND - middle - 1,
                dao.rowsWritten
            )
            assertEquals(0, dao.rowsUpdated)
            assertEquals(SIX_THOUSAND - middle - 1, dao.rowsMoved)
            assertEquals(1, dao.rowsDeleted)
        }

    @Test
    fun `a write that fails is followed by a write of the whole queue, and then by diffs again`() = runTest {
        val (store, dao) = loadedWith(50)
        dao.failNextWrite = true
        runCatching { store.save(QueueSnapshot(queueOf(51), currentIndex = 0)) }

        store.save(QueueSnapshot(queueOf(52), currentIndex = 0))
        assertEquals(1, dao.replaceAllCalls)
        assertEquals(52, dao.rows.size)
        dao.resetCounters()

        store.save(QueueSnapshot(queueOf(53), currentIndex = 0))
        assertEquals(1, dao.rowsWritten)
        assertEquals(0, dao.replaceAllCalls)
    }

    @Test
    fun `the same item queued twice stays in step`() = runTest {
        val dao = FakeQueueDao()
        val store = RoomQueueStore(dao)
        store.replace(QueueSnapshot(listOf(entry("a"), entry("b"), entry("a")), currentIndex = 2))
        store.load()
        dao.resetCounters()

        store.save(QueueSnapshot(listOf(entry("a"), entry("a"), entry("b")), currentIndex = 1))

        assertEquals(listOf("a", "a", "b"), dao.table().map { it.itemId })
        assertEquals(listOf(false, true, false), dao.table().map { it.isCurrent })
    }

    @Test
    fun `a restore after load writes a diff and ends with the backup's queue`() = runTest {
        val (store, dao) = loadedWith(100)

        store.replace(QueueSnapshot(queueOf(100).drop(1) + entry("fresh"), currentIndex = 0))

        assertEquals(0, dao.replaceAllCalls)
        assertEquals("fresh", dao.table().last().itemId)
        assertEquals(100, dao.rows.size)
    }

    /**
     * The table after a diff write must equal the table after a wholesale replace, for any sequence of
     * edits: a second store that never holds a copy of the table (it is told to `replace` into an empty
     * one each time) is the reference, so it writes the whole queue every time.
     */
    @Test
    fun `after any run of random edits the table equals what a wholesale replace leaves`() = runTest {
        repeat(SEEDS) { seed ->
            val random = Random(seed)
            val dao = FakeQueueDao()
            val store = RoomQueueStore(dao)
            var snapshot = QueueSnapshot(queueOf(random.nextInt(0, 40)), currentIndex = 0)
            store.replace(snapshot)
            store.load()
            var fresh = 0
            repeat(EDITS) { step ->
                snapshot = edited(snapshot, random) { "n${fresh++}" }
                store.save(snapshot)
                val reference = FakeQueueDao()
                RoomQueueStore(reference).replace(snapshot)
                assertEquals("seed $seed step $step", withoutIds(reference.table()), withoutIds(dao.table()))
                assertEquals(
                    "ids are unique, seed $seed step $step",
                    dao.rows.size,
                    dao.rows.map { it.rowId }.toSet().size
                )
            }
            val reloaded = RoomQueueStore(dao).load()
            assertEquals(snapshot.entries.map { it.item.item.id }, reloaded.entries.map { it.item.item.id })
            assertEquals(snapshot.currentIndex, reloaded.currentIndex)
        }
    }

    @Test
    fun `a diff writes far fewer rows than the whole queue over a long run of edits`() = runTest {
        val random = Random(SEEDS)
        val dao = FakeQueueDao()
        val store = RoomQueueStore(dao)
        var snapshot = QueueSnapshot(queueOf(SIX_THOUSAND), currentIndex = 0)
        store.replace(snapshot)
        store.load()
        dao.resetCounters()
        var fresh = 0
        var wholesale = 0
        repeat(LONG_RUN) {
            snapshot = if (snapshot.entries.isNotEmpty() && random.nextInt(2) == 0) {
                snapshot.copy(currentIndex = (snapshot.currentIndex + 1) % snapshot.entries.size)
            } else {
                edited(snapshot, random) { "n${fresh++}" }
            }
            store.save(snapshot)
            wholesale += 2 * snapshot.entries.size
        }
        println(
            "dewidebug queue 6k: $LONG_RUN saves, diff wrote ${dao.rowsWritten} rows, " +
                "whole-queue replace would write $wholesale"
        )
        assertTrue("${dao.rowsWritten} of $wholesale", dao.rowsWritten < wholesale / 2)
        assertNotEquals(0, dao.rowsWritten)
    }

    private fun edited(from: QueueSnapshot, random: Random, newId: () -> String): QueueSnapshot {
        val entries = from.entries.toMutableList()
        val playing = from.current?.item?.item?.id
        applyEdit(entries, random, newId)
        val cursor = when {
            entries.isEmpty() -> QueueSnapshot.NOTHING_PLAYING
            random.nextInt(CURSOR_MOVES) == 0 -> random.nextInt(-1, entries.size)
            else -> entries.indexOfFirst { it.item.item.id == playing }
        }
        return QueueSnapshot(entries, cursor)
    }

    private fun applyEdit(entries: MutableList<QueueEntry>, random: Random, newId: () -> String) {
        when (random.nextInt(EDIT_KINDS)) {
            0 -> entries.add(random.nextInt(0, entries.size + 1), entry(newId(), group = groupOrNone(random)))
            1 -> if (entries.isNotEmpty()) entries.removeAt(random.nextInt(entries.size))
            2 -> if (entries.size > 1) move(entries, random)
            3 -> if (entries.isNotEmpty()) replaceOne(entries, random)
            4 -> entries.shuffle(random)
            5 -> if (entries.isNotEmpty()) entries.add(random.nextInt(0, entries.size + 1), entries.random(random))
            6 -> entries.clear()
            else -> entries.addAll(queueOf(random.nextInt(0, 5)).map { entry("b${random.nextInt(1_000)}") })
        }
    }

    private fun move(entries: MutableList<QueueEntry>, random: Random) {
        val moved = entries.removeAt(random.nextInt(entries.size))
        entries.add(random.nextInt(0, entries.size + 1), moved)
    }

    private fun replaceOne(entries: MutableList<QueueEntry>, random: Random) {
        val at = random.nextInt(entries.size)
        val id = entries[at].item.item.id.value
        entries[at] = entry(id, title = "Edited ${random.nextInt()}", group = groupOrNone(random), at = 5L)
    }

    private fun groupOrNone(random: Random): QueueGroup? {
        if (random.nextBoolean()) return null
        return QueueGroup("g${random.nextInt(3)}", "Group")
    }

    private companion object {
        const val SIX_THOUSAND = 6_000
        const val SEEDS = 40
        const val EDITS = 60
        const val LONG_RUN = 200
        const val EDIT_KINDS = 8
        const val CURSOR_MOVES = 4
    }
}
