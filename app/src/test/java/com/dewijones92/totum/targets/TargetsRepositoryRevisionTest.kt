package com.dewijones92.totum.targets

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.targets.QueueChange
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetRevisions
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.OperationEnd
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TargetsRepositoryRevisionTest {

    private class Pi : TargetsApi {
        val asked = mutableListOf<List<Pair<String, Long>>>()
        var answer: List<TargetState> = emptyList()

        override suspend fun targets(): HomeAnswer<TargetsAnswer> {
            asked += emptyList<Pair<String, Long>>()
            return HomeAnswer.Ok(TargetsAnswer(answer))
        }

        override suspend fun targets(held: List<TargetState>): HomeAnswer<TargetsAnswer> {
            asked += TargetRevisions.decodeHave(TargetRevisions.encodeHave(held)).toList()
            return HomeAnswer.Ok(TargetsAnswer(answer))
        }

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("not used")

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.No("not used")
    }

    private class OlderPi : TargetsApi {
        var reads = 0
        var answer: List<TargetState> = emptyList()

        override suspend fun targets(): HomeAnswer<TargetsAnswer> {
            reads++
            return HomeAnswer.Ok(TargetsAnswer(answer))
        }

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("not used")

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.No("not used")
    }

    private fun repositoryOver(api: TargetsApi) = TargetsRepository(
        api,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        TestScope(UnconfinedTestDispatcher()),
        working = Dispatchers.Unconfined,
    )

    private fun entries(count: Int) = (0 until count).map {
        TargetEntry(BackupItem("item-$it", "src", "Title $it", contentKind = "STANDARD", playbackType = "AUDIO"))
    }

    private fun deck(revision: Long, count: Int = 3, at: Int = 0, unchanged: Boolean = false) = TargetState(
        Target("lg-tv", "LG TV", TargetKind.TV),
        entries = if (unchanged) emptyList() else entries(count),
        at = at,
        revision = revision,
        entriesUnchanged = unchanged,
    )

    @Test
    fun `the second read names the revision it holds for each deck`() = runTest {
        val pi = Pi().apply { answer = listOf(deck(revision = 5)) }
        val repository = repositoryOver(pi)

        repository.refresh("first")
        repository.refresh("second")

        assertEquals(listOf(emptyList(), listOf("lg-tv" to 5L)), pi.asked)
    }

    @Test
    fun `an unchanged answer keeps the entries the phone holds and takes the new place`() = runTest {
        val pi = Pi().apply { answer = listOf(deck(revision = 5, count = 3, at = 0)) }
        val repository = repositoryOver(pi)
        repository.refresh("first")

        pi.answer = listOf(deck(revision = 5, at = 2, unchanged = true))
        repository.refresh("second")

        val shown = repository.targets.value.single()
        assertEquals(3, shown.entries.size)
        assertEquals(2, shown.at)
        assertFalse(shown.entriesUnchanged)
    }

    @Test
    fun `a changed answer replaces the entries and the next read asks with the new revision`() = runTest {
        val pi = Pi().apply { answer = listOf(deck(revision = 5, count = 3)) }
        val repository = repositoryOver(pi)
        repository.refresh("first")

        pi.answer = listOf(deck(revision = 6, count = 5))
        repository.refresh("second")
        repository.refresh("third")

        assertEquals(5, repository.targets.value.single().entries.size)
        assertEquals(listOf("lg-tv" to 6L), pi.asked.last())
    }

    @Test
    fun `an unchanged answer about a revision it does not hold leaves what it holds and asks again`() = runTest {
        val pi = Pi().apply { answer = listOf(deck(revision = 6, count = 4, at = 1)) }
        val repository = repositoryOver(pi)
        repository.refresh("first")

        pi.answer = listOf(deck(revision = 5, at = 3, unchanged = true))
        repository.refresh("second")
        pi.answer = listOf(deck(revision = 6, count = 4, at = 3))
        repository.refresh("third")

        assertEquals(listOf("lg-tv" to 6L), pi.asked[1])
        assertEquals(listOf("lg-tv" to 6L), pi.asked[2])
        assertEquals(3, repository.targets.value.single().at)
        assertEquals(4, repository.targets.value.single().entries.size)
    }

    @Test
    fun `a Pi that sends no revisions is read in full every time and nothing is asked of it`() = runTest {
        val pi = OlderPi().apply { answer = listOf(deck(revision = 0, count = 3)) }
        val repository = repositoryOver(pi)

        repository.refresh("first")
        pi.answer = listOf(deck(revision = 0, count = 4))
        repository.refresh("second")

        assertEquals(2, pi.reads)
        assertEquals(4, repository.targets.value.single().entries.size)
    }

    @Test
    fun `a Pi that does not understand revisions is never asked for one it did not give`() = runTest {
        val pi = Pi().apply { answer = listOf(deck(revision = 0, count = 3)) }
        val repository = repositoryOver(pi)

        repository.refresh("first")
        repository.refresh("second")

        assertEquals(listOf(emptyList(), emptyList<Pair<String, Long>>()), pi.asked)
    }

    /** Has one more row than the phone read, and answers a play with that change alone, or not at all. */
    private inner class PiThatTookAPlay(private val answersThePlay: Boolean) : TargetsApi {
        val read = deck(revision = 5, count = 3).copy(revisionMark = "m1")
        private val now = deck(revision = 6, count = 4).copy(revisionMark = "m1", playing = true)
        val heldAtEachRead = mutableListOf<List<String?>>()
        private var taken = false

        override suspend fun targets(): HomeAnswer<TargetsAnswer> = targets(emptyList())

        override suspend fun targets(held: List<TargetState>): HomeAnswer<TargetsAnswer> {
            heldAtEachRead += held.map { it.revisionMark }
            return HomeAnswer.Ok(TargetsAnswer(listOf(if (taken) toldTo(held.firstOrNull()) else read)))
        }

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            queue(id, request, null)

        override suspend fun queue(
            id: String,
            request: TargetQueueRequest,
            held: TargetState?,
        ): HomeAnswer<TargetState> {
            taken = true
            return if (answersThePlay) HomeAnswer.Ok(toldTo(held)) else HomeAnswer.No("no answer", unreachable = true)
        }

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> =
            HomeAnswer.No("not used")

        private fun toldTo(held: TargetState?) = if (held?.revision == read.revision) {
            now.copy(entries = emptyList(), change = QueueChange.between(5, read.entries, now.entries))
        } else {
            now
        }
    }

    private fun playOf(id: String) = Redirected(
        "lg-tv",
        "LG TV",
        listOf(
            PlayableItem(
                MediaItem(MediaItemId(id), SourceId("src"), "Title", publishedAt = null, duration = null),
                PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
            ),
        ),
        QueueMode.END,
        null,
        null,
        heldBefore = entries(3).mapTo(HashSet()) { it.item.itemId },
    )

    @Test
    fun `an add answered with only the new row shows the whole queue, and counts as taken`() = runTest {
        val repository = repositoryOver(PiThatTookAPlay(answersThePlay = true))
        repository.refresh("first")

        val end = repository.redirect(playOf("item-3"))

        assertEquals(OperationEnd.Done(1), end)
        assertEquals(entries(4), repository.targets.value.single().entries)
    }

    @Test
    fun `the look after a lost answer names the list this phone holds, and finds the add in the change`() = runTest {
        val pi = PiThatTookAPlay(answersThePlay = false)
        val repository = repositoryOver(pi)
        repository.refresh("first")

        val end = repository.redirect(playOf("item-3"))

        assertEquals(OperationEnd.Done(1), end)
        assertEquals(listOf(emptyList(), listOf("m1")), pi.heldAtEachRead)
        assertEquals(entries(4), repository.targets.value.single().entries)
    }
}
