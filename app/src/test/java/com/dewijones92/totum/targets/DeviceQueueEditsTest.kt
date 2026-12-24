package com.dewijones92.totum.targets

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsApi
import com.dewijones92.totum.data.queue.GroupDestination
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.applying
import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.data.targets.NoCaptions
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetCaptions
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetSegment
import com.dewijones92.totum.data.targets.TargetSkips
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.TargetsAnswer
import com.dewijones92.totum.data.targets.toSnapshot
import com.dewijones92.totum.data.targets.toTargetEntries
import com.dewijones92.totum.queue.edit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DeviceQueueEditsTest {

    private class Pi(var version: Int = QueueEdit.VERSION) : TargetsApi {
        var state = TargetState(
            Target(DEVICE, "Speaker", TargetKind.SPEAKER),
            entries = QueueEditCases.start.toTargetEntries(),
            at = QueueEditCases.start.currentIndex,
            playing = true,
            positionMs = 5_000,
            revision = 10,
        )
        val controls = mutableListOf<TargetControl>()
        var gate: CompletableDeferred<Unit>? = null
        var answer: HomeAnswer<TargetState>? = null

        override suspend fun targets(): HomeAnswer<TargetsAnswer> =
            HomeAnswer.Ok(TargetsAnswer(listOf(state), queueEdits = version))

        override suspend fun queue(id: String, request: TargetQueueRequest): HomeAnswer<TargetState> =
            HomeAnswer.No("not used")

        override suspend fun control(id: String, control: TargetControl): HomeAnswer<TargetState> {
            controls += control
            gate?.await()
            answer?.let { return it }
            control.edit?.let(::apply)
            return HomeAnswer.Ok(state)
        }

        private fun apply(edit: QueueEdit) {
            val edited = state.entries.toSnapshot(state.at).applying(edit, "the Pi")
            state = state.copy(
                entries = edited.toTargetEntries(),
                at = edited.currentIndex,
                revision = state.revision + 1,
            )
        }
    }

    private val pi = Pi()

    private fun repositoryOver(api: TargetsApi) = TargetsRepository(
        api,
        { Requester("me", "My phone") },
        InMemoryTargetColours(),
        TestScope(UnconfinedTestDispatcher()),
    )

    private suspend fun reading(api: TargetsApi = pi) = repositoryOver(api).also { it.refresh("first") }

    private val TargetsRepository.device get() = targets.value.single()
    private val TargetsRepository.order get() = device.entries.map { it.item.itemId }
    private val startOrder = QueueEditCases.start.entries.map { it.item.item.id.value }
    private val groupUp = QueueEdit.MoveGroup("group:d", "a", after = false)
    private val groupUpOrder = "d1 d2 a b1 b2 c e".split(' ')

    @Test
    fun `every edit is on the screen at once, before the Pi has answered, as the phone's own queue would show it`() =
        runTest {
            QueueEditCases.all.forEach { case ->
                val slow = Pi().apply { gate = CompletableDeferred() }
                val repository = reading(slow)

                repository.queues.on(DEVICE).edit(case.edit)

                assertEquals(case.name, case.order, repository.order)
                assertEquals(case.name, case.playingOnADevice, repository.device.current?.item?.itemId)
            }
        }

    @Test
    fun `the segments and the subtitle note of what was playing go with it, and stay while it plays on`() = runTest {
        val skips = TargetSkips(segments = listOf(TargetSegment(1_000, 2_000, "sponsor")))
        val captions = TargetCaptions(language = "cy", whyNone = NoCaptions.PICTURE_ONLY.name)
        QueueEditCases.all.forEach { case ->
            val slow = Pi().apply { gate = CompletableDeferred() }
            slow.state = slow.state.copy(skips = skips, captions = captions)
            val repository = reading(slow)

            repository.queues.on(DEVICE).edit(case.edit)

            val playsOn = case.playingOnADevice == QueueEditCases.PLAYING
            assertEquals(case.name, skips.takeIf { playsOn }, repository.device.skips)
            assertEquals(
                case.name,
                if (playsOn) captions else TargetCaptions(language = "cy"),
                repository.device.captions,
            )
        }
    }

    @Test
    fun `a read that was already on its way does not undo what the screen shows`() = runTest {
        pi.gate = CompletableDeferred()
        val repository = reading()
        repository.queues.on(DEVICE).edit(groupUp)

        repository.refresh("an old picture")

        assertEquals(groupUpOrder, repository.order)
    }

    @Test
    fun `a read while a shuffle waits keeps the first shuffle on the screen, even once the Pi has made it`() = runTest {
        pi.gate = CompletableDeferred()
        val repository = reading()
        val edit = QueueEdit.ShuffleUpNext(seed = 7)
        repository.queues.on(DEVICE).edit(edit)
        val first = repository.order

        val shuffledThere = pi.state.entries.toSnapshot(pi.state.at).applying(edit, "the Pi")
        pi.state = pi.state.copy(entries = shuffledThere.toTargetEntries())
        repository.refresh("the Pi has shuffled, its answer is still on the way")

        assertEquals(first, repository.order)
    }

    @Test
    fun `the place goes on moving while an edit waits`() = runTest {
        pi.gate = CompletableDeferred()
        val repository = reading()
        repository.queues.on(DEVICE).edit(groupUp)

        pi.state = pi.state.copy(at = 2, positionMs = 9_000)
        repository.refresh("the next item began")

        assertEquals("b2", repository.device.current?.item?.itemId)
        assertEquals(9_000L, repository.device.positionMs)
    }

    @Test
    fun `an edit the Pi refuses as out of date is taken back, and the queue is read again`() = runTest {
        val repository = reading()
        pi.gate = CompletableDeferred()
        repository.queues.on(DEVICE).edit(groupUp)
        pi.state = pi.state.copy(entries = pi.state.entries.dropLast(1), revision = 11)
        pi.answer = HomeAnswer.No("⚠️ The queue changed since you looked", 409)

        pi.gate?.complete(Unit)

        assertEquals(startOrder.dropLast(1), repository.order)
        assertEquals("⚠️ The queue changed since you looked", repository.problem.value)
    }

    @Test
    fun `an edit that never reached the Pi is taken back`() = runTest {
        val repository = reading()
        pi.answer = HomeAnswer.No("❌ The home server didn't answer", unreachable = true)

        repository.queues.on(DEVICE).edit(groupUp)

        assertEquals(startOrder, repository.order)
        assertNotNull(repository.problem.value)
    }

    @Test
    fun `edits made quickly reach the Pi one at a time, in the order they were made`() = runTest {
        val first = CompletableDeferred<Unit>()
        pi.gate = first
        val repository = reading()

        repository.queues.on(DEVICE).edit(groupUp)
        repository.queues.on(DEVICE).edit(QueueEdit.Remove(listOf("c")))
        assertEquals("only the first is on its way", 1, pi.controls.size)
        assertEquals("both are on the screen", groupUpOrder - "c", repository.order)
        first.complete(Unit)

        assertEquals(listOf(groupUp, QueueEdit.Remove(listOf("c"))), pi.controls.map { it.edit })
        assertEquals(groupUpOrder - "c", repository.order)
    }

    @Test
    fun `an edit says which item the phone saw playing`() = runTest {
        reading().queues.on(DEVICE).edit(QueueEdit.PlayInstead("e"))

        assertEquals("b1", pi.controls.single().playingId)
    }

    @Test
    fun `an edit that would change nothing is not sent`() = runTest {
        val edited = reading().queues.on(DEVICE).edit(QueueEdit.Move("a", "b1", after = false))

        assertFalse(edited!!.changed)
        assertTrue(pi.controls.isEmpty())
    }

    @Test
    fun `a reorder is taken back by an undo that names the revision the edit answered with`() = runTest {
        val repository = reading()
        val edited = repository.queues.on(DEVICE).edit(QueueEdit.CurrentAfter("d1"))!!

        pi.gate = CompletableDeferred()
        edited.undo()

        assertEquals(TargetAction.UNDO, pi.controls.last().action)
        assertEquals(11L, pi.controls.last().revision)
        assertEquals("the old order shows at once", startOrder, repository.order)
    }

    @Test
    fun `one removed row is put back where it was, whatever has changed since`() = runTest {
        val repository = reading()
        val edited = repository.queues.on(DEVICE).edit(QueueEdit.Remove(listOf("d1")))!!
        repository.queues.on(DEVICE).edit(QueueEdit.Remove(listOf("e")))

        edited.undo()

        assertEquals("a b1 b2 c d1 d2".split(' '), repository.order)
        assertEquals("group:d", repository.device.entries.first { it.item.itemId == "d1" }.groupId)
    }

    @Test
    fun `an older Pi is sent the whole order for a reorder, and the names of what left for a removal`() = runTest {
        val older = Pi(version = 0)
        val repository = reading(older)

        val moved = repository.queues.on(DEVICE).edit(groupUp)!!
        assertEquals(TargetAction.RESTORE_ORDER, older.controls.last().action)
        assertEquals(groupUpOrder, older.controls.last().itemIds)

        moved.undo()
        assertEquals(TargetAction.RESTORE_ORDER, older.controls.last().action)
        assertEquals(startOrder, older.controls.last().itemIds)

        repository.queues.on(DEVICE).edit(QueueEdit.RemoveGroup("group:d"))
        assertEquals(TargetAction.REMOVE, older.controls.last().action)
        assertEquals(listOf("d1", "d2"), older.controls.last().itemIds)
        assertFalse(older.controls.last().stopIfCurrent)

        repository.queues.on(DEVICE).edit(QueueEdit.Clear)
        assertEquals(startOrder, older.controls.last().itemIds)
        assertTrue("clearing stops the device", older.controls.last().stopIfCurrent)
        assertTrue("an older Pi never sees an action it does not know", older.controls.none { it.edit != null })
    }

    @Test
    fun `an older Pi cannot put a removed row back, so only a reorder can be undone there`() = runTest {
        val onAnOlderPi = reading(Pi(version = 0)).queues.on(DEVICE)
        val onThisPi = reading().queues.on(DEVICE)
        val removal = QueueEdit.Remove(listOf("d1"))

        assertTrue("a reorder", onAnOlderPi.edit(groupUp)!!.canGoBack)
        assertFalse("a removed row", onAnOlderPi.edit(removal)!!.canGoBack)
        assertTrue("a removed row, once the Pi is updated", onThisPi.edit(removal)!!.canGoBack)
    }

    @Test
    fun `an edit an older Pi cannot make is not sent, and nothing moves on the screen`() = runTest {
        val older = Pi(version = 0)
        val repository = reading(older)
        val beyondIt = listOf(
            QueueEdit.PlayInstead("e"),
            QueueEdit.ShuffleAndPlayGroup("group:d", seed = 1),
            QueueEdit.ShuffleTogether(listOf("c", "e"), "mix", "Mix", seed = 1),
        )

        beyondIt.forEach { edit ->
            assertFalse(edit.summary, repository.queues.can(edit))
            assertNull(edit.summary, repository.queues.on(DEVICE).edit(edit))
        }

        assertTrue(older.controls.isEmpty())
        assertEquals(startOrder, repository.order)
        assertTrue(repository.queues.can(QueueEdit.MoveGroupTo("group:d", GroupDestination.TOP)))
    }

    private companion object {
        const val DEVICE = "bar"
    }
}
