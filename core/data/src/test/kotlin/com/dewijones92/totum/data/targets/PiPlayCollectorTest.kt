package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsClient
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PiPlayCollectorTest {

    private var now = 10_000L
    private val journal = TargetPlayJournal("e1", firstSeq = 1, held = emptyList(), clock = { now })
    private val cursor = InMemoryPlayCursor()
    private val recorded = mutableListOf<Pair<String, PlayedOn>>()
    private val recordedAt = mutableListOf<Long>()
    private val asked = mutableListOf<Long?>()
    private var offer: (Long?) -> HomeAnswer<TargetPlaysAnswer> = { HomeAnswer.Ok(journal.answer(it)) }
    private var recordFails = false

    private val collector = PiPlayCollector(
        fetch = { after ->
            asked += after
            offer(after)
        },
        cursors = cursor,
        record = { item: PlayableItem, on: PlayedOn, atMs: Long ->
            if (recordFails) error("history is not writable")
            recorded += item.item.id.value to on
            recordedAt += atMs
        },
        clock = { now },
    )

    private fun playOnTv(id: String) = journal.append(listOf(began(lgTv, id)))

    private suspend fun look(why: String = "test") {
        now += 5_000
        collector.collect(why)
    }

    @Test
    fun `the first contact adopts the log's head and records none of the plays already in it`() = runTest {
        playOnTv("old1")
        playOnTv("old2")

        look()

        assertEquals(emptyList<Pair<String, PlayedOn>>(), recorded)
        assertEquals(PlayCursor("e1", 2), cursor.load())
        assertEquals(PiPlayLog.OFFERED, collector.log)
        assertTrue(collector.piHoldsLog)
        assertEquals(listOf<Long?>(null), asked)
    }

    @Test
    fun `a play that began after the first contact is recorded once with its device, oldest first`() = runTest {
        look()
        playOnTv("a")
        playOnTv("b")

        look()
        look()

        assertEquals(
            listOf("a" to PlayedOn("lg-tv", "📺 LG TV"), "b" to PlayedOn("lg-tv", "📺 LG TV")),
            recorded,
        )
        assertEquals(PlayCursor("e1", 2), cursor.load())
    }

    @Test
    fun `a play is handed to History at the time the Pi saw it begin, not the time it was collected`() = runTest {
        look()
        val began = now
        playOnTv("a")
        now += 7_200_000
        look()

        assertEquals(listOf(began), recordedAt)
    }

    @Test
    fun `the cursor survives a restart so a play already recorded is not recorded again`() = runTest {
        look()
        playOnTv("a")
        look()
        val restarted = PiPlayCollector(
            fetch = { after ->
                asked += after
                offer(after)
            },
            cursors = cursor,
            record = { item, on, _ -> recorded += item.item.id.value to on },
            clock = { now },
        )

        now += 5_000
        restarted.collect("after restart")
        playOnTv("b")
        now += 5_000
        restarted.collect("after restart")

        assertEquals(listOf("a", "b"), recorded.map { it.first })
        assertEquals(listOf<Long?>(1L, 1L), asked.takeLast(2))
    }

    @Test
    fun `a lower latest on the same epoch adopts it and records nothing`() = runTest {
        cursor.save(PlayCursor("e1", 40))
        playOnTv("a")

        look()

        assertEquals(emptyList<Pair<String, PlayedOn>>(), recorded)
        assertEquals(PlayCursor("e1", 1), cursor.load())
    }

    @Test
    fun `a new epoch means a new log so it is read from the start and every play in it is recorded`() = runTest {
        cursor.save(PlayCursor("old-epoch", 40))
        playOnTv("a")
        playOnTv("b")

        look()

        assertEquals(listOf<Long?>(40L, 0L), asked)
        assertEquals(listOf("a", "b"), recorded.map { it.first })
        assertEquals(PlayCursor("e1", 2), cursor.load())
    }

    @Test
    fun `a 404 means an older Pi so the phone keeps recording from what it reads`() = runTest {
        offer = { HomeAnswer.No("needs updating", TargetsClient.NOT_FOUND) }

        look()

        assertEquals(PiPlayLog.NOT_OFFERED, collector.log)
        assertFalse(collector.piHoldsLog)
        assertEquals(null, cursor.load())
    }

    @Test
    fun `a Pi that gains a log later is noticed on the next read`() = runTest {
        offer = { HomeAnswer.No("needs updating", TargetsClient.NOT_FOUND) }
        look()
        offer = { HomeAnswer.Ok(journal.answer(it)) }

        look()

        assertTrue(collector.piHoldsLog)
    }

    @Test
    fun `a failure that is not a 404 leaves the mode and the cursor alone`() = runTest {
        look()
        playOnTv("a")
        offer = { HomeAnswer.No("could not reach the home server", 502) }

        look()

        assertEquals(PiPlayLog.OFFERED, collector.log)
        assertEquals(PlayCursor("e1", 0), cursor.load())
        assertEquals(emptyList<Pair<String, PlayedOn>>(), recorded)
    }

    @Test
    fun `an unreachable Pi before any answer leaves the mode unknown so the old recorder still runs`() = runTest {
        offer = { HomeAnswer.No("could not reach the home server") }

        look()

        assertEquals(PiPlayLog.UNKNOWN, collector.log)
        assertFalse(collector.piHoldsLog)
    }

    @Test
    fun `reads closer together than the gap ask the Pi once`() = runTest {
        collector.collect("first")
        collector.collect("a moment later")
        now += 100
        collector.collect("still too soon")

        assertEquals(1, asked.size)
    }

    @Test
    fun `a play whose item cannot be read is skipped and the cursor still moves past it`() = runTest {
        look()
        journal.append(listOf(began(lgTv, "ok")))
        val unreadable = BackupItem("x", "c", "T", contentKind = "STANDARD", playbackType = "VIDEO", handle = null)
        val broken = TargetPlayEntry(2, "lg-tv", "📺 LG TV", unreadable, now)
        offer = { HomeAnswer.Ok(TargetPlaysAnswer("e1", 2, journal.all() + broken)) }

        look()

        assertEquals(listOf("ok"), recorded.map { it.first })
        assertEquals(PlayCursor("e1", 2), cursor.load())
    }

    @Test
    fun `a record that throws keeps the cursor at the last play that landed and the rest is retried`() = runTest {
        look()
        playOnTv("a")
        playOnTv("b")
        recordFails = true

        look()

        assertEquals(PlayCursor("e1", 0), cursor.load())
        assertEquals(emptyList<Pair<String, PlayedOn>>(), recorded)

        recordFails = false
        look()

        assertEquals(listOf("a", "b"), recorded.map { it.first })
        assertEquals(PlayCursor("e1", 2), cursor.load())
    }

    @Test
    fun `more plays than one answer holds are read over several rounds, in order`() = runTest {
        look()
        repeat(5) { playOnTv("p$it") }
        offer = { after -> HomeAnswer.Ok(journal.answer(after, limit = 2)) }

        look()

        assertEquals(listOf("p0", "p1", "p2", "p3", "p4"), recorded.map { it.first })
        assertEquals(PlayCursor("e1", 5), cursor.load())
    }

    @Test
    fun `an empty answer after plays were pruned still moves the cursor to the latest`() = runTest {
        look()
        playOnTv("a")
        offer = { HomeAnswer.Ok(TargetPlaysAnswer("e1", 9)) }

        look()

        assertEquals(PlayCursor("e1", 9), cursor.load())
        assertEquals(emptyList<Pair<String, PlayedOn>>(), recorded)
    }
}
