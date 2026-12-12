package com.dewijones92.totum.data.digest

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.transcript.Cue
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PreSummarySyncTest {

    private class FakePi(var ready: List<PreSummary> = emptyList(), var up: Boolean = true) : PreSummariesApi {
        val sent = mutableListOf<List<String>>()

        override suspend fun send(candidates: PreSummaryCandidates): HomeAnswer<PreSummaryList> {
            sent += candidates.items.map { it.itemId }
            return if (up) HomeAnswer.Ok(PreSummaryList(ready, candidates.items.size)) else HomeAnswer.No("❌ down")
        }

        override suspend fun ready(): HomeAnswer<PreSummaryList> = HomeAnswer.Ok(PreSummaryList(ready))
    }

    private fun item(id: String, minutes: Int) = BackupItem(
        itemId = id,
        sourceId = "s",
        title = "T $id",
        contentKind = "STANDARD",
        playbackType = "VIDEO",
        handle = "https://y/watch?v=$id",
        durationMs = minutes * 60_000L,
    )

    private fun summary(id: String, blocks: Int = 100) =
        PreSummary(id, "T $id", TranscriptDigest(listOf("Line."), emptyList()), blocks, 9L)

    private val digests = DigestService({ null }, InMemoryDigestStore(), clock = { 1L })

    private fun sync(pi: FakePi?, on: Boolean, queue: List<BackupItem>) =
        PreSummarySync({ pi }, digests, { on }, { queue })

    @Test
    fun `switched off, nothing is sent but an empty list, once, and nothing is taken`() = runTest {
        val pi = FakePi(ready = listOf(summary("a")))
        val sync = sync(pi, on = false, queue = listOf(item("a", 30)))
        sync.sync()
        sync.sync()
        assertEquals(listOf(emptyList<String>()), pi.sent)
        assertTrue(digests.digests.value.isEmpty())
    }

    @Test
    fun `switched on, only long items go, in the queue's order, and ready summaries are kept`() = runTest {
        val pi = FakePi(ready = listOf(summary("b")))
        val result = sync(pi, on = true, queue = listOf(item("short", 3), item("b", 40), item("c", 25))).sync()
        assertEquals(listOf(listOf("b", "c")), pi.sent)
        assertEquals(1, result.adopted)
        assertTrue(digests.digests.value.getValue("b").fromHome)
    }

    @Test
    fun `a summary the phone already holds is not overwritten`() = runTest {
        val subject = DigestSubject("b", "T b", "", 2400)
        digests.adoptFromHome(summary("b").copy(digest = TranscriptDigest(listOf("Mine."), emptyList())))
        val pi = FakePi(ready = listOf(summary("b")))
        val result = sync(pi, on = true, queue = listOf(item("b", 40))).sync()
        assertEquals(0, result.adopted)
        assertEquals("Mine.", digests.digests.value.getValue(subject.itemId).digest.tldr.single())
    }

    @Test
    fun `a Pi that cannot be reached leaves the phone as it was`() = runTest {
        val pi = FakePi(up = false)
        val result = sync(pi, on = true, queue = listOf(item("b", 40))).sync()
        assertEquals(0, result.adopted)
        assertTrue(result.note, "did not take the list" in result.note)
        assertEquals(true, digests.digests.value.isEmpty())
    }

    @Test
    fun `no home server at all is a quiet skip`() = runTest {
        val result = sync(null, on = true, queue = listOf(item("b", 40))).sync()
        assertEquals(0, result.sent)
        assertTrue("no home server" in result.note)
    }

    @Test
    fun `a home summary is used when its block count is within a few, a phone one needs an exact match`() {
        val cues = (0 until 400).map { Cue(it * 20_000L, it * 20_000L + 1000, "line number $it of the talk") }
        val blocks = TranscriptText.blocks(cues).size
        val subject = DigestSubject("v", "T", "", 8000)
        digests.adoptFromHome(summary("v", blocks = blocks + 1))
        assertNotNull(digests.saved(subject, cues))
        val other =
            DigestService({ null }, InMemoryDigestStore(mapOf("v" to StoredDigest(summary("v").digest, 1, blocks + 1))))
        assertNull(other.saved(subject, cues))
        val far = DigestService({ null }, InMemoryDigestStore())
        far.adoptFromHome(summary("v", blocks = blocks + 50))
        assertNull(far.saved(subject, cues))
    }

    @Test
    fun `the rules keep long items only, no repeats, at most thirty`() {
        val many = (1..50).map { item("v$it", 30) } + item("v1", 30) + item("short", 2)
        val kept = PreSummaryRules.candidatesFrom(many)
        assertEquals(PreSummaryRules.MAX_CANDIDATES, kept.size)
        assertFalse(kept.any { it.itemId == "short" })
        assertEquals(kept.size, kept.map { it.itemId }.toSet().size)
        assertEquals(
            listOf("a", "c"),
            PreSummaryRules.pick(listOf(item("a", 30), item("b", 30), item("c", 30)), alreadyDone = setOf("b"), max = 2)
                .map { it.itemId },
        )
    }
}
