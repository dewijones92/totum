package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TroubleKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckResilienceTest {

    private val player = RecordingPlayer()
    private val link = ConnectingLink()
    private val dir = Files.createTempDirectory("deck-resilience").toFile()

    @Volatile
    private var failingItem: String? = null

    private val sounds = TargetSounds { item, _ ->
        check(item.item.id.value != failingItem) { "the stream lookup for ${item.item.id.value} blew up" }
        "https://sound/${item.item.id.value}"
    }

    private fun deck() = TargetDeck(speaker(), player, link, sounds, dir.resolve("bar.json"))

    private val source = TargetSource { listOf(FoundTarget(speaker()) { TargetKit(player, link) }) }

    private fun twoItems(startAtMs: Long? = null) =
        TargetQueueRequest(listOf(podcastItem("a"), podcastItem("b")), QueueMode.REPLACE, startAtMs = startAtMs)

    @Test
    fun `an item that ends when the next one's start throws leaves the deck standing, and says why`() = runBlocking {
        val deck = deck()
        deck.enqueue(twoItems())
        failingItem = "b"

        val thrown = runCatching { deck.ended(failed = false) }.exceptionOrNull()

        assertNull("ended() threw out of the deck: $thrown", thrown)
        val state = deck.state()
        assertEquals(false, state.playing)
        assertEquals(TroubleKind.COULD_NOT_PLAY, state.trouble?.kind)

        failingItem = null
        deck.control(TargetControl(TargetAction.JUMP, index = 1))
        assertEquals("https://sound/b", player.requests.last().url)
        assertTrue(deck.state().playing)
    }

    private suspend fun waitFor(what: String, done: suspend () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!done() && System.currentTimeMillis() < deadline) delay(POLL_MS)
        assertTrue("gave up waiting for $what", done())
    }

    @Test
    fun `a player saying its item ended, when the next start throws, does not cancel the server's scope`() =
        runBlocking {
            var aliveAfter: Boolean? = null
            val outcome = runCatching {
                coroutineScope {
                    val decks = TargetDecks(dir, this + Dispatchers.Default, sounds, listOf(source))
                    val deck = decks.deck("bar") ?: error("no bar")
                    deck.enqueue(twoItems())
                    failingItem = "b"

                    player.onEnded(false)
                    waitFor("the end to be handled") { deck.state().trouble != null || !coroutineContext.job.isActive }

                    aliveAfter = coroutineContext.job.isActive
                    coroutineContext.cancelChildren()
                }
            }

            assertEquals("the scope outcome was $outcome", true, aliveAfter)
            assertNull("the scope failed: ${outcome.exceptionOrNull()}", outcome.exceptionOrNull())
        }

    @Test
    fun `a player callback that throws anywhere in the deck does not cancel the server's scope`() = runBlocking {
        var aliveAfter: Boolean? = null
        val outcome = runCatching {
            coroutineScope {
                val decks = TargetDecks(dir, this + Dispatchers.Default, sounds, listOf(source))
                val deck = decks.deck("bar") ?: error("no bar")
                deck.enqueue(twoItems())
                player.stopFails = true

                player.onLost("the connection was LOST")
                waitFor("the loss to be handled") { deck.state().trouble != null || !coroutineContext.job.isActive }
                delay(SETTLE_MS)

                aliveAfter = coroutineContext.job.isActive
                coroutineContext.cancelChildren()
            }
        }

        assertEquals("the scope outcome was $outcome", true, aliveAfter)
        assertNull("the scope failed: ${outcome.exceptionOrNull()}", outcome.exceptionOrNull())
    }

    @Test
    fun `a look-ahead lookup that throws does not cancel the server's scope`() = runBlocking {
        var aliveAfter: Boolean? = null
        failingItem = "b"
        val outcome = runCatching {
            coroutineScope {
                val decks = TargetDecks(dir, this + Dispatchers.Default, sounds, listOf(source))
                val deck = decks.deck("bar") ?: error("no bar")
                deck.enqueue(twoItems())
                delay(SETTLE_MS)

                aliveAfter = coroutineContext.job.isActive
                coroutineContext.cancelChildren()
            }
        }

        assertEquals("the scope outcome was $outcome", true, aliveAfter)
        assertNull("the scope failed: ${outcome.exceptionOrNull()}", outcome.exceptionOrNull())
    }

    @Test
    fun `changing the sound while the player cannot say where it is restarts from the saved place`() =
        runBlocking {
            val deck = deck()
            deck.enqueue(TargetQueueRequest(listOf(podcastItem("a")), QueueMode.REPLACE, startAtMs = 5_000L))
            player.positionMs = null

            deck.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(skipSilence = true)))

            assertEquals(2, player.requests.size)
            assertEquals(5_000L, player.requests.last().startAtMs)
        }

    @Test
    fun `a start that is cancelled while it looks up its stream is a cancellation, not a trouble to report`() =
        runBlocking {
            val deck = TargetDeck(
                speaker(),
                player,
                link,
                TargetSounds { item, _ -> if (item.item.id.value == "b") awaitCancellation() else "https://s/a" },
                dir.resolve("hang.json"),
            )
            deck.enqueue(twoItems())

            val ended = launch(Dispatchers.Default) { deck.ended(failed = false) }
            delay(SETTLE_MS)
            ended.cancelAndJoin()

            assertTrue(ended.isCancelled)
            assertNull(deck.state().trouble)
        }

    private companion object {
        const val WAIT_MS = 5_000L
        const val POLL_MS = 20L
        const val SETTLE_MS = 400L
    }
}
