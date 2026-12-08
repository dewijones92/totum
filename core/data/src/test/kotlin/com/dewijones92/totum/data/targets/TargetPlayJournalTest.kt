package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.toBackup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetPlayJournalTest {

    private var now = 1_000_000L

    private fun journal(
        held: List<TargetPlayEntry> = emptyList(),
        firstSeq: Long = 1,
        maxPlays: Int = TargetPlayJournal.MAX_PLAYS,
        maxAgeMs: Long = TargetPlayJournal.MAX_AGE_MS,
    ) = TargetPlayJournal("epoch-1", firstSeq, held, { now }, maxPlays, maxAgeMs)

    private fun entry(seq: Long, atMs: Long) =
        TargetPlayEntry(seq, "lg-tv", "📺 LG TV", playableFilm("f$seq").toBackup(), atMs)

    @Test
    fun `each play gets the next number, the device's id and its marked label, and when it began`() {
        val journal = journal()

        val added = journal.append(listOf(began(lgTv, "a"), began(soundbar, "b")))

        assertEquals(listOf(1L, 2L), added.map { it.seq })
        assertEquals(listOf("lg-tv", "bar"), added.map { it.targetId })
        assertEquals(listOf("📺 LG TV", "🔈 Soundbar"), added.map { it.label })
        assertEquals(listOf("a", "b"), added.map { it.item.itemId })
        assertEquals(listOf(now, now), added.map { it.atMs })
        assertEquals(2L, journal.latest)
    }

    @Test
    fun `numbering carries on from the first number it is given, whatever it holds`() {
        val journal = journal(firstSeq = 41)

        assertEquals(40L, journal.latest)
        assertEquals(listOf(41L), journal.append(listOf(began(lgTv, "a"))).map { it.seq })
    }

    @Test
    fun `numbering never goes back below what the held plays already carry`() {
        val journal = journal(held = listOf(entry(9, now)), firstSeq = 1)

        assertEquals(10L, journal.append(listOf(began(lgTv, "a"))).single().seq)
    }

    @Test
    fun `asking after a number answers the later plays oldest first with the latest number`() {
        val journal = journal()
        journal.append(listOf(began(lgTv, "a"), began(lgTv, "b"), began(lgTv, "c")))

        val answer = journal.answer(after = 1)

        assertEquals("epoch-1", answer.epoch)
        assertEquals(3L, answer.latest)
        assertEquals(listOf(2L, 3L), answer.plays.map { it.seq })
    }

    @Test
    fun `asking with no number answers the head only, none of the plays`() {
        val journal = journal()
        journal.append(listOf(began(lgTv, "a")))

        val answer = journal.answer(after = null)

        assertTrue(answer.plays.isEmpty())
        assertEquals(1L, answer.latest)
    }

    @Test
    fun `an answer is capped and the next ask carries on from its last play`() {
        val journal = journal()
        journal.append((1..5).map { began(lgTv, "f$it") })

        val first = journal.answer(after = 0, limit = 2)
        val next = journal.answer(after = first.plays.last().seq, limit = 2)

        assertEquals(listOf(1L, 2L), first.plays.map { it.seq })
        assertEquals(listOf(3L, 4L), next.plays.map { it.seq })
    }

    @Test
    fun `only the latest plays are kept once past the cap`() {
        val journal = journal(maxPlays = 3)
        journal.append((1..5).map { began(lgTv, "f$it") })

        val gone = journal.prune()

        assertEquals(listOf(1L, 2L), gone.map { it.seq })
        assertEquals(listOf(3L, 4L, 5L), journal.all().map { it.seq })
        assertEquals(5L, journal.latest)
    }

    @Test
    fun `plays older than the age limit are dropped and the numbering is not reused`() {
        val journal = journal(maxAgeMs = 1_000)
        journal.append(listOf(began(lgTv, "a")))
        now += 5_000

        val gone = journal.prune()

        assertEquals(listOf(1L), gone.map { it.seq })
        assertTrue(journal.all().isEmpty())
        assertEquals(1L, journal.latest)
        assertEquals(2L, journal.append(listOf(began(lgTv, "b"))).single().seq)
    }

    @Test
    fun `pruning with nothing to prune changes nothing`() {
        val journal = journal()
        journal.append(listOf(began(lgTv, "a")))

        assertTrue(journal.prune().isEmpty())
        assertEquals(1, journal.size)
    }
}
