package com.dewijones92.totum.data.home

import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.targets.QueueChange
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class WholeQueuesTest {

    private fun rows(ids: String) = ids.map {
        TargetEntry(BackupItem("$it", "src", "Title $it", contentKind = "STANDARD", playbackType = "AUDIO"))
    }

    private fun deck(ids: String, revision: Long, id: String = "bar") =
        TargetState(Target(id, id), entries = rows(ids), at = 0, revision = revision, revisionMark = "m1")

    /** Answers with the change when the phone names a mark, and in full when it does not. */
    private inner class Pi(var now: List<TargetState>, var spoils: Boolean = false) : TargetsApi {
        val asked = mutableListOf<List<TargetState>>()
        var readsAnswered = Int.MAX_VALUE
        var remembers: List<TargetEntry>? = null

        override suspend fun targets(): HomeAnswer<TargetsAnswer> = targets(emptyList())

        override suspend fun targets(held: List<TargetState>): HomeAnswer<TargetsAnswer> {
            asked += held
            if (readsAnswered-- <= 0) return HomeAnswer.No(HomePiCall.DID_NOT_ANSWER, unreachable = true)
            val told = now.map { state -> toldTo(held.firstOrNull { it.target == state.target }, state) }
            return HomeAnswer.Ok(TargetsAnswer(told))
        }

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> = said(id, null)

        override suspend fun queue(
            id: String,
            request: TargetQueueRequest,
            held: TargetState?,
        ): HomeAnswer<TargetState> = said(id, held)

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> = said(id, null)

        override suspend fun control(
            id: String,
            control: TargetControl,
            held: TargetState?,
        ): HomeAnswer<TargetState> = said(id, held)

        private fun said(id: String, held: TargetState?): HomeAnswer<TargetState> {
            asked += listOfNotNull(held)
            return HomeAnswer.Ok(toldTo(held, now.first { it.target.id == id }))
        }

        private fun toldTo(held: TargetState?, state: TargetState): TargetState {
            if (held == null || held.revisionMark == null) return state
            if (held.revision == state.revision) return state.copy(entries = emptyList(), entriesUnchanged = true)
            val change = QueueChange.between(held.revision, remembers ?: held.entries, state.entries) ?: return state
            return state.copy(
                entries = emptyList(),
                change = if (spoils) change.copy(check = change.check + 1) else change,
            )
        }
    }

    private val held = deck("abc", 5)
    private val pause = TargetControl(TargetAction.PAUSE)
    private val play = TargetQueueRequest(emptyList(), QueueMode.PLAY)

    private fun <T> HomeAnswer<T>.ok(): T = (this as HomeAnswer.Ok).value

    @Test
    fun `a play, a control and a read give the whole list from what changed, with one request each`() = runTest {
        val pi = Pi(listOf(deck("aXbc", 6)))
        val whole = WholeQueues(pi, Dispatchers.Unconfined)

        val answers = listOf(
            whole.queue("bar", play, held).ok(),
            whole.control("bar", pause, held).ok(),
            whole.targets(listOf(held)).ok().targets.single(),
        )

        answers.forEach {
            assertEquals(rows("aXbc"), it.entries)
            assertNull(it.change)
            assertEquals(6L, it.revision)
        }
        assertEquals(3, pi.asked.size)
    }

    /** A list that knows which threads its rows were read on. */
    private class WatchedRows(private val rows: List<TargetEntry>) : AbstractList<TargetEntry>() {
        val readOn: MutableSet<Thread> = ConcurrentHashMap.newKeySet()
        override val size get() = rows.size
        override fun get(index: Int): TargetEntry = rows[index].also { readOn += Thread.currentThread() }
    }

    @Test
    fun `the whole list is made on the working thread, and never on the one that asked`() {
        lateinit var worker: Thread
        val working = Executors.newSingleThreadExecutor { task -> Thread(task).also { worker = it } }
            .asCoroutineDispatcher()
        working.use {
            val whole = WholeQueues(Pi(listOf(deck("aXbc", 6))).apply { remembers = rows("abc") }, working)
            val asks = listOf<suspend (TargetState) -> TargetState>(
                { whole.queue("bar", play, it).ok() },
                { whole.control("bar", pause, it).ok() },
                { whole.targets(listOf(it)).ok().targets.single() },
            )

            asks.forEach { ask ->
                val watched = WatchedRows(rows("abc"))
                val made = runBlocking { ask(held.copy(entries = watched)) }

                assertEquals(setOf(worker), watched.readOn.toSet())
                assertEquals(rows("aXbc"), made.entries)
            }
        }
    }

    @Test
    fun `a change that does not add up is followed by one read in full, and the list is right`() = runTest {
        val pi = Pi(listOf(deck("aXbc", 6)), spoils = true)
        val whole = WholeQueues(pi, Dispatchers.Unconfined)

        assertEquals(rows("aXbc"), whole.queue("bar", play, held).ok().entries)
        assertEquals("the play and one read, which names nothing it holds", listOf(1, 0), pi.asked.map { it.size })
    }

    @Test
    fun `a read that does not add up reads that device in full once, and the others keep what they hold`() = runTest {
        val tv = deck("pq", 9, id = "tv")
        val pi = Pi(listOf(deck("aXbc", 6), tv), spoils = true)

        val read = WholeQueues(pi, Dispatchers.Unconfined).targets(listOf(held, tv)).ok().targets

        assertEquals(listOf(rows("aXbc"), rows("pq")), read.map { it.entries })
        assertEquals(listOf(listOf("bar", "tv"), listOf("tv")), pi.asked.map { asked -> asked.map { it.target.id } })
    }

    @Test
    fun `twice in a row for one device and no more changes are asked for there, only there`() = runTest {
        val tv = deck("pq", 9, id = "tv")
        val pi = Pi(listOf(deck("aXbc", 6), tv), spoils = true)
        val whole = WholeQueues(pi, Dispatchers.Unconfined)

        repeat(2) { whole.targets(listOf(held, tv)) }
        pi.asked.clear()
        repeat(3) { assertEquals(rows("aXbc"), whole.targets(listOf(held, tv)).ok().targets.first().entries) }

        assertEquals("one request each time", 3, pi.asked.size)
        pi.asked.forEach { asked -> assertEquals(listOf(null, "m1"), asked.map { it.revisionMark }) }
    }

    @Test
    fun `one that adds up in between starts the count again`() = runTest {
        val pi = Pi(listOf(deck("aXbc", 6)))
        val whole = WholeQueues(pi, Dispatchers.Unconfined)

        listOf(true, false, true, false).forEach { spoils ->
            pi.spoils = spoils
            whole.targets(listOf(held))
        }

        assertEquals("m1", pi.asked.last().single().revisionMark)
    }

    @Test
    fun `when the read in full gets no answer, the play has no clear answer`() = runTest {
        val pi = Pi(listOf(deck("aXbc", 6)), spoils = true).apply { readsAnswered = 0 }
        val whole = WholeQueues(pi, Dispatchers.Unconfined)

        val answer = whole.queue("bar", play, held)

        assertTrue("$answer", answer is HomeAnswer.No && answer.unreachable && answer.httpCode == null)
    }

    @Test
    fun `when the read in full after a read gets no answer, the old list is not given as a fresh one`() = runTest {
        val pi = Pi(listOf(deck("aXbc", 6)), spoils = true).apply { readsAnswered = 1 }

        val answer = WholeQueues(pi, Dispatchers.Unconfined).targets(listOf(held))

        assertTrue("$answer", answer is HomeAnswer.No && answer.unreachable && answer.httpCode == null)
        assertEquals(2, pi.asked.size)
    }

    @Test
    fun `an older Pi that knows no marks is read as before`() = runTest {
        val pi = Pi(listOf(deck("aXbc", 0).copy(revisionMark = null)))
        val whole = WholeQueues(pi, Dispatchers.Unconfined)

        val first = whole.targets(emptyList()).ok().targets
        val second = whole.queue("bar", play, first.single()).ok()

        assertEquals(rows("aXbc"), second.entries)
        assertEquals(2, pi.asked.size)
    }
}
