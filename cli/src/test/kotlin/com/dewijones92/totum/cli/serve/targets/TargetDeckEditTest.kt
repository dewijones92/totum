package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.queue.GroupDestination
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class TargetDeckEditTest {

    private val dir = Files.createTempDirectory("deck-edit").toFile()
    private val gates = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val asked = CopyOnWriteArrayList<String>()
    private val sounds = TargetSounds { item, _ ->
        asked += item.item.id.value
        gates[item.item.id.value]?.await()
        "https://sound/${item.item.id.value}"
    }

    private class Held(val deck: TargetDeck, val player: RecordingPlayer) {
        val order get() = deck.state().ids()
        val playing get() = deck.state().current?.item?.itemId
    }

    private fun TargetState.ids() = entries.map { it.item.itemId }

    private suspend fun holdingTheTable(name: String = "bar"): Held {
        val player = RecordingPlayer()
        val deck = TargetDeck(speaker(), player, ConnectingLink(), sounds, dir.resolve("$name.json"))
        runsOf(QueueEditCases.start.entries).forEach { (group, items) ->
            deck.enqueue(
                TargetQueueRequest(items, QueueMode.END, groupId = group?.id, groupTitle = group?.title),
            )
        }
        deck.control(TargetControl(TargetAction.JUMP, index = 1, itemId = QueueEditCases.PLAYING))
        return Held(deck, player)
    }

    private fun runsOf(entries: List<QueueEntry>) = entries
        .fold(emptyList<Pair<QueueGroup?, List<QueueEntry>>>()) { runs, entry ->
            val last = runs.lastOrNull()
            if (last != null && last.first == entry.group) {
                runs.dropLast(1) + (last.first to last.second + entry)
            } else {
                runs + (entry.group to listOf(entry))
            }
        }
        .map { (group, run) -> group to run.map { it.item.toBackup() } }

    private suspend fun TargetDeck.edit(edit: QueueEdit, playing: String? = null) =
        control(TargetControl(TargetAction.EDIT, edit = edit, playingId = playing))

    private suspend fun TargetDeck.undo(revision: Long) =
        control(TargetControl(TargetAction.UNDO, revision = revision))

    @Test
    fun `every edit gives a playing deck the order and the playing item the phone's queue gets`() = runBlocking {
        QueueEditCases.all.forEachIndexed { n, case ->
            val held = holdingTheTable("playing-$n")

            val state = held.deck.edit(case.edit, playing = QueueEditCases.PLAYING)

            assertEquals(case.name, case.order, state.ids())
            assertEquals(case.name, case.playingOnADevice, state.current?.item?.itemId)
            assertEquals(case.name, case.playingOnADevice != null, state.playing)
            case.playingOnADevice?.let { assertEquals(case.name, it, held.player.requests.last().itemId) }
        }
    }

    @Test
    fun `an edit while it plays does not restart the item that is playing`() = runBlocking {
        QueueEditCases.all.filter { it.playingOnADevice == QueueEditCases.PLAYING }.forEachIndexed { n, case ->
            val held = holdingTheTable("steady-$n")
            val before = held.player.requests.size

            held.deck.edit(case.edit)

            assertEquals(case.name, before, held.player.requests.size)
        }
    }

    @Test
    fun `every edit gives a paused deck the same order, and only one that starts an item starts one`() = runBlocking {
        QueueEditCases.all.forEachIndexed { n, case ->
            val held = holdingTheTable("paused-$n")
            held.deck.control(TargetControl(TargetAction.PAUSE))

            val state = held.deck.edit(case.edit)

            assertEquals(case.name, case.order, state.ids())
            assertEquals(case.name, case.edit.startsAnItem, state.playing)
        }
    }

    @Test
    fun `clearing the queue stops the device`() = runBlocking {
        val held = holdingTheTable()

        val state = held.deck.edit(QueueEdit.Clear)

        assertTrue(held.player.stopped)
        assertFalse(state.linked)
        assertEquals(-1, state.at)
    }

    @Test
    fun `an edit survives the Pi restarting`() = runBlocking {
        val held = holdingTheTable()
        held.deck.edit(QueueEdit.MoveGroup("group:d", "a", after = false))

        val restarted = TargetDeck(speaker(), RecordingPlayer(), ConnectingLink(), sounds, dir.resolve("bar.json"))

        assertEquals("d1 d2 a b1 b2 c e".split(' '), restarted.state().ids())
        assertEquals("b1", restarted.state().current?.item?.itemId)
    }

    @Test
    fun `an edit that depends on what plays is refused when something else plays, and changes nothing`() =
        runBlocking {
            val edits = QueueEditCases.all.map { it.edit }.filter { it.needsTheSamePlaying }
            edits.forEachIndexed { n, edit ->
                val held = holdingTheTable("stale-$n")

                val stale = runCatching { held.deck.edit(edit, playing = "a") }.exceptionOrNull()

                assertTrue("${edit.summary} threw $stale", stale is StaleEdit)
                assertEquals(edit.summary, QueueEditCases.start.entries.map { it.item.item.id.value }, held.order)
                assertEquals(edit.summary, "b1", held.playing)
            }
        }

    @Test
    fun `a removal made while something else was seen playing still removes the row it names`() = runBlocking {
        val held = holdingTheTable()

        held.deck.edit(QueueEdit.Remove(listOf("e")), playing = "a")

        assertFalse("e" in held.order)
    }

    @Test
    fun `an undo puts back the order and the rows, and the playing item goes on playing`() = runBlocking {
        val edits = QueueEditCases.all.filter { it.playingOnADevice == QueueEditCases.PLAYING }
        edits.forEachIndexed { n, case ->
            val held = holdingTheTable("undo-$n")
            val before = held.deck.state()
            val starts = held.player.requests.size

            val edited = held.deck.edit(case.edit)
            val state = held.deck.undo(edited.revision)

            assertEquals(case.name, before.entries, state.entries)
            assertEquals(case.name, "b1", state.current?.item?.itemId)
            assertEquals(case.name, starts, held.player.requests.size)
        }
    }

    @Test
    fun `an undo is refused once the queue has changed again, and the newer change stays`() = runBlocking {
        val held = holdingTheTable()
        val edited = held.deck.edit(QueueEdit.MoveGroupTo("group:d", GroupDestination.TOP))
        held.deck.edit(QueueEdit.Remove(listOf("c")))

        val stale = runCatching { held.deck.undo(edited.revision) }.exceptionOrNull()

        assertTrue("threw $stale", stale is StaleEdit)
        assertEquals("d1 d2 a b1 b2 e".split(' '), held.order)
    }

    @Test
    fun `a pause or the next item starting does not stop an undo`() = runBlocking {
        val held = holdingTheTable()
        val edited = held.deck.edit(QueueEdit.CurrentAfter("d1"))
        held.deck.control(TargetControl(TargetAction.NEXT))

        val state = held.deck.undo(edited.revision)

        assertEquals("a b1 b2 c d1 d2 e".split(' '), state.ids())
        assertEquals("d2", state.current?.item?.itemId)
    }

    @Test
    fun `undoing a clear gives the queue back resting where it was`() = runBlocking {
        val held = holdingTheTable()
        val cleared = held.deck.edit(QueueEdit.Clear)

        val state = held.deck.undo(cleared.revision)

        assertEquals("a b1 b2 c d1 d2 e".split(' '), state.ids())
        assertEquals("b1", state.current?.item?.itemId)
        assertFalse(state.playing)
    }

    @Test
    fun `an undo with nothing to undo is refused`() = runBlocking {
        val held = holdingTheTable()

        val stale = runCatching { held.deck.undo(held.deck.state().revision) }.exceptionOrNull()

        assertTrue("threw $stale", stale is StaleEdit)
    }

    @Test
    fun `removing what is playing while the next choice is being looked up leaves that choice to start`() =
        runBlocking {
            val held = holdingTheTable()
            gates["e"] = CompletableDeferred()
            val jump = CoroutineScope(Dispatchers.Default).launch {
                held.deck.control(TargetControl(TargetAction.JUMP, index = 6, itemId = "e"))
            }
            repeat(WAIT_TRIES) { if ("e" !in asked) delay(WAIT_STEP_MS) }

            held.deck.edit(QueueEdit.Remove(listOf("b1")))
            gates.getValue("e").complete(Unit)
            jump.join()

            assertEquals("e", held.playing)
            assertEquals(listOf("https://sound/b1", "https://sound/e"), held.player.requests.takeLast(2).map { it.url })
        }

    @Test
    fun `an edit while the first start waits for the link still starts the right item`() = runBlocking {
        val player = RecordingPlayer()
        val deck = TargetDeck(speaker(), player, ConnectingLink(), sounds, dir.resolve("waiting.json"))
        deck.accept(TargetQueueRequest(listOf("a", "b", "c").map(::podcastItem), QueueMode.REPLACE, startItemId = "b"))

        deck.edit(QueueEdit.Move("c", "a", after = false))
        assertTrue("the start still waits", deck.state().starting)
        deck.startPending()

        assertEquals(listOf("c", "a", "b"), deck.state().ids())
        assertEquals(listOf("b"), player.requests.map { it.itemId })
    }

    @Test
    fun `clearing while the first start waits calls it off`() = runBlocking {
        val player = RecordingPlayer()
        val deck = TargetDeck(speaker(), player, ConnectingLink(), sounds, dir.resolve("called-off.json"))
        deck.accept(TargetQueueRequest(listOf(podcastItem("a")), QueueMode.REPLACE))

        deck.edit(QueueEdit.Clear)
        deck.startPending()

        assertFalse(deck.state().starting)
        assertTrue(player.requests.isEmpty())
    }

    @Test
    fun `a queue sent with an item twice holds it once`() = runBlocking {
        val deck = TargetDeck(speaker(), RecordingPlayer(), ConnectingLink(), sounds, dir.resolve("twice.json"))

        deck.enqueue(TargetQueueRequest(listOf("a", "b", "a", "c").map(::podcastItem), QueueMode.REPLACE))

        assertEquals(listOf("a", "b", "c"), deck.state().ids())
    }

    @Test
    fun `every row says when it was added, and an edit keeps that`() = runBlocking {
        val held = holdingTheTable()
        val before = held.deck.state().entries.associate { it.item.itemId to it.addedAtMs }
        assertTrue(before.values.all { it != null })

        val state = held.deck.edit(QueueEdit.ShuffleUpNext(1))

        assertEquals(before, state.entries.associate { it.item.itemId to it.addedAtMs })
    }

    private companion object {
        const val WAIT_TRIES = 200
        const val WAIT_STEP_MS = 10L
    }
}
