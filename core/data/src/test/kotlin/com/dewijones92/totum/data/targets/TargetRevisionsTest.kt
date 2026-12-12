package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.backup.BackupItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TargetRevisionsTest {

    private fun entries(count: Int) = (0 until count).map {
        TargetEntry(
            BackupItem(
                itemId = "video-$it",
                sourceId = "channel-${it % 40}",
                title = "A realistic video title, number $it of the queue",
                author = "A channel name",
                thumbnailUrl = "https://i.ytimg.com/vi/video$it/hqdefault.jpg",
                mediaUrl = null,
                contentKind = "STANDARD",
                playbackType = "VIDEO",
                handle = "https://www.youtube.com/watch?v=video$it",
                durationMs = 600_000,
                sourceUrl = "https://www.youtube.com/channel/chan${it % 40}",
                publishedText = "3 months ago",
                viewsText = "1.2M views",
            ),
            addedBy = "A phone",
        )
    }

    private fun state(
        id: String = "tv",
        count: Int = 3,
        revision: Long = 7,
        at: Int = 0,
        positionMs: Long = 1_000,
        playing: Boolean = true,
    ) = TargetState(
        Target(id, id, TargetKind.TV),
        entries = entries(count),
        at = at,
        playing = playing,
        positionMs = positionMs,
        revision = revision,
    )

    @Test
    fun `a deck whose entries the phone already holds is answered with its place and state and no entries`() {
        val answered = TargetRevisions.answer(listOf(state(at = 2, positionMs = 5_000)), mapOf("tv" to 7L)).single()

        assertTrue(answered.entriesUnchanged)
        assertTrue(answered.entries.isEmpty())
        assertEquals(7L, answered.revision)
        assertEquals(2, answered.at)
        assertEquals(5_000L, answered.positionMs)
        assertTrue(answered.playing)
    }

    @Test
    fun `an older phone that sends no revision is answered in full`() {
        val answered = TargetRevisions.answer(listOf(state()), emptyMap()).single()

        assertFalse(answered.entriesUnchanged)
        assertEquals(3, answered.entries.size)
    }

    @Test
    fun `a phone holding an older revision is answered in full`() {
        val answered = TargetRevisions.answer(listOf(state(revision = 8)), mapOf("tv" to 7L)).single()

        assertFalse(answered.entriesUnchanged)
        assertEquals(3, answered.entries.size)
    }

    @Test
    fun `a deck that carries no revision is never answered as unchanged`() {
        val answered = TargetRevisions.answer(listOf(state(revision = 0)), mapOf("tv" to 0L)).single()

        assertFalse(answered.entriesUnchanged)
        assertEquals(3, answered.entries.size)
    }

    @Test
    fun `only the decks that match are shortened`() {
        val answered = TargetRevisions.answer(
            listOf(state("tv", revision = 7), state("bar", revision = 4)),
            mapOf("tv" to 7L, "bar" to 3L),
        )

        assertEquals(listOf(true, false), answered.map { it.entriesUnchanged })
    }

    @Test
    fun `an unchanged answer is put back together from the entries the phone holds`() {
        val held = state(at = 0, positionMs = 1_000)
        val read = TargetRevisions.answer(listOf(state(at = 2, positionMs = 9_000)), mapOf("tv" to 7L))

        val restored = TargetRevisions.restore(read, listOf(held))

        val whole = restored.states.single()
        assertFalse(whole.entriesUnchanged)
        assertEquals(held.entries, whole.entries)
        assertEquals(2, whole.at)
        assertEquals(9_000L, whole.positionMs)
        assertTrue(restored.keptHeld.isEmpty())
    }

    @Test
    fun `a full answer is passed through untouched`() {
        val read = listOf(state(revision = 9))

        val restored = TargetRevisions.restore(read, listOf(state(revision = 7)))

        assertEquals(read, restored.states)
        assertTrue(restored.keptHeld.isEmpty())
    }

    @Test
    fun `an unchanged answer for a revision the phone no longer holds leaves what it holds and says so`() {
        val held = state(revision = 8, at = 1)
        val read = TargetRevisions.answer(listOf(state(revision = 7, at = 2)), mapOf("tv" to 7L))

        val restored = TargetRevisions.restore(read, listOf(held))

        assertEquals(listOf(held), restored.states)
        assertEquals(listOf("tv"), restored.keptHeld)
    }

    @Test
    fun `the revisions a phone holds travel as one value each and read back`() {
        val held = listOf(state("tv", revision = 7), state("a@b:c", revision = 12), state("new", revision = 0))

        val sent = TargetRevisions.encodeHave(held)

        assertEquals(mapOf("tv" to 7L, "a@b:c" to 12L), TargetRevisions.decodeHave(sent))
        assertEquals("a deck with no revision is not offered", 2, sent.size)
    }

    @Test
    fun `junk in the asked-for revisions is ignored, not an error`() {
        val read = TargetRevisions.decodeHave(listOf("7@tv", "x@bar", "@none", "9", "-4@neg", "12@"))

        assertEquals(mapOf("tv" to 7L), read)
    }

    @Test
    fun `an unchanged read of a deck of 1548 entries is a small fraction of the full read`() {
        val deck = state(count = DEEPEST_DECK)
        val full = TargetsJson.encodeToString(TargetsAnswer.serializer(), TargetsAnswer(listOf(deck))).length
        val unchanged = TargetsJson.encodeToString(
            TargetsAnswer.serializer(),
            TargetsAnswer(TargetRevisions.answer(listOf(deck), mapOf("tv" to 7L))),
        ).length

        println("dewidebug targets read of $DEEPEST_DECK entries: full=$full bytes unchanged=$unchanged bytes")
        assertTrue("$unchanged of $full", unchanged * 100 < full)
    }

    private companion object {
        const val DEEPEST_DECK = 1_548
    }
}
