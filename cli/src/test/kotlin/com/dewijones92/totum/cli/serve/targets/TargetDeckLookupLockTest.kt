package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.domain.RepeatMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList

class TargetDeckLookupLockTest {

    private val player = RecordingPlayer()
    private val link = ConnectingLink()
    private val dir = Files.createTempDirectory("deck-lookup-lock").toFile()
    private val gates = ConcurrentHashMap<String, CompletableDeferred<Unit>>()
    private val asked = CopyOnWriteArrayList<String>()

    private val sounds = TargetSounds { item, _ ->
        val id = item.item.id.value
        asked += id
        gates[id]?.await()
        "https://sound/$id"
    }

    private fun deck() = TargetDeck(speaker(), player, link, sounds, dir.resolve("bar.json"))

    private suspend fun playing(vararg ids: String): TargetDeck = deck().also {
        it.enqueue(TargetQueueRequest(ids.map(::podcastItem), QueueMode.REPLACE))
    }

    private suspend fun waitFor(what: String, done: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!done() && System.currentTimeMillis() < deadline) delay(POLL_MS)
        assertTrue("gave up waiting for $what", done())
    }

    private suspend fun itemEndedWhileLookingUp(deck: TargetDeck, slow: String): Job {
        gates[slow] = CompletableDeferred()
        val ended = CoroutineScope(Dispatchers.Default).launch { deck.ended(failed = false) }
        waitFor("the look-up of $slow to begin") { slow in asked }
        return ended
    }

    private suspend fun <T> promptly(what: String, block: suspend () -> T): T {
        val answered = withTimeoutOrNull(PROMPT_MS) { block() }
        assertNotNull("$what did not answer within ${PROMPT_MS}ms: it is waiting behind the look-up", answered)
        return answered!!
    }

    @Test
    fun `Pause is answered at once while a stream look-up hangs, and nothing plays afterwards`() = runBlocking {
        val deck = playing("a", "b")
        val ended = itemEndedWhileLookingUp(deck, "b")

        val state = promptly("Pause") { deck.control(TargetControl(TargetAction.PAUSE)) }
        gates.getValue("b").complete(Unit)
        ended.join()

        assertFalse(state.playing)
        assertEquals("only the first item was ever played", listOf("https://sound/a"), player.requests.map { it.url })
        assertFalse(deck.state().playing)
    }

    @Test
    fun `Stop while a look-up runs answers at once, and the look-up returning later starts nothing`() = runBlocking {
        val deck = playing("a", "b")
        val ended = itemEndedWhileLookingUp(deck, "b")

        promptly("Stop") { deck.control(TargetControl(TargetAction.STOP)) }
        gates.getValue("b").complete(Unit)
        ended.join()

        assertEquals(listOf("https://sound/a"), player.requests.map { it.url })
        assertFalse(deck.state().playing)
    }

    @Test
    fun `a Jump during a look-up wins, and the earlier look-up's result is dropped`() = runBlocking {
        val deck = playing("a", "b", "c")
        val ended = itemEndedWhileLookingUp(deck, "b")

        val state = promptly("Jump") { deck.control(TargetControl(TargetAction.JUMP, index = 2)) }
        gates.getValue("b").complete(Unit)
        ended.join()

        assertEquals(2, state.at)
        assertEquals(listOf("https://sound/a", "https://sound/c"), player.requests.map { it.url })
        assertEquals(2, deck.state().at)
        assertTrue(deck.state().playing)
    }

    @Test
    fun `a control that does not change what plays is answered at once and the start still happens`() = runBlocking {
        val deck = playing("a", "b")
        val ended = itemEndedWhileLookingUp(deck, "b")

        promptly("Repeat") { deck.control(TargetControl(TargetAction.REPEAT, repeat = RepeatMode.QUEUE)) }
        gates.getValue("b").complete(Unit)
        ended.join()

        assertEquals(listOf("https://sound/a", "https://sound/b"), player.requests.map { it.url })
        assertEquals(1, deck.state().at)
        assertTrue(deck.state().playing)
    }

    @Test
    fun `a sound change during a look-up is applied to the item being started, not a second start`() = runBlocking {
        val deck = playing("a", "b")
        val ended = itemEndedWhileLookingUp(deck, "b")

        promptly("Sound") { deck.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(skipSilence = true))) }
        gates.getValue("b").complete(Unit)
        ended.join()

        assertEquals(listOf("https://sound/a", "https://sound/b"), player.requests.map { it.url })
        assertTrue(player.requests.last().sound.skipSilence)
        assertEquals(1, deck.state().at)
    }

    @Test
    fun `removing the item being looked up carries on with whatever now sits in its place`() = runBlocking {
        val deck = playing("a", "b", "c")
        val ended = itemEndedWhileLookingUp(deck, "b")

        promptly("Remove") { deck.control(TargetControl(TargetAction.REMOVE, itemIds = listOf("b"))) }
        gates.getValue("b").complete(Unit)
        ended.join()

        assertEquals(listOf("https://sound/a", "https://sound/c"), player.requests.map { it.url })
        assertEquals(1, deck.state().at)
        assertTrue(deck.state().playing)
    }

    private fun TargetDeck.order() = state().entries.map { it.item.itemId }

    private fun <T> loggingDiag(block: (CopyOnWriteArrayList<String>) -> T): T {
        val logged = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
        try {
            return block(logged)
        } finally {
            Diag.sink = Diag.Sink { _, _, _, _ -> }
        }
    }

    private suspend fun waitForUnlockedLookUp(logged: List<String>, id: String) =
        waitFor("the deck to be unlocked for the look-up of $id") {
            logged.any { "looking up $id with the deck unlocked" in it }
        }

    @Test
    fun `a play next during the look-up of a jump lands after the item being started, not after the old one`() =
        loggingDiag { logged ->
            runBlocking {
                val deck = playing("a", "b", "c")
                gates["c"] = CompletableDeferred()
                val jump = CoroutineScope(Dispatchers.Default).launch {
                    deck.control(TargetControl(TargetAction.JUMP, index = 2))
                }
                waitForUnlockedLookUp(logged, "c")

                promptly("Play next") {
                    deck.enqueue(TargetQueueRequest(listOf(podcastItem("x")), QueueMode.NEXT))
                }
                gates.getValue("c").complete(Unit)
                jump.join()

                assertEquals(listOf("a", "b", "c", "x"), deck.order())
                assertEquals(2, deck.state().at)
                assertEquals(listOf("https://sound/a", "https://sound/c"), player.requests.map { it.url })
            }
        }

    @Test
    fun `an add to the end while the first item of a play is being looked up queues it and does not take over`() =
        loggingDiag { logged ->
            runBlocking {
                val deck = deck()
                gates["a"] = CompletableDeferred()
                val play = CoroutineScope(Dispatchers.Default).launch {
                    deck.enqueue(TargetQueueRequest(listOf(podcastItem("a")), QueueMode.PLAY))
                }
                waitForUnlockedLookUp(logged, "a")

                promptly("Add to the end") {
                    deck.enqueue(TargetQueueRequest(listOf(podcastItem("b")), QueueMode.END))
                }
                gates.getValue("a").complete(Unit)
                play.join()

                assertEquals(listOf("a", "b"), deck.order())
                assertEquals(listOf("https://sound/a"), player.requests.map { it.url })
                assertEquals(0, deck.state().at)
                assertTrue(deck.state().playing)
            }
        }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 20L
        const val PROMPT_MS = 2_000L
    }
}
