package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SoundSettings
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TroubleKind
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckGuardedStartTest {

    private val player = RecordingPlayer()
    private val link = ConnectingLink()
    private val dir = Files.createTempDirectory("deck-guarded-start").toFile()

    @Volatile
    private var failingItem: String? = null

    @Volatile
    private var unplayableItem: String? = null

    private val sounds = TargetSounds { item, _ ->
        check(item.item.id.value != failingItem) { "the stream lookup for ${item.item.id.value} blew up" }
        if (item.item.id.value == unplayableItem) null else "https://sound/${item.item.id.value}"
    }

    private fun deck() = TargetDeck(speaker(), player, link, sounds, dir.resolve("bar.json"))

    private suspend fun playingAB(): TargetDeck = deck().also {
        it.enqueue(TargetQueueRequest(listOf(podcastItem("a"), podcastItem("b")), QueueMode.REPLACE))
    }

    private suspend fun assertSurvives(deck: TargetDeck, failing: String, ask: suspend () -> Unit) {
        failingItem = failing
        val thrown = runCatching { ask() }.exceptionOrNull()

        assertNull("the control threw out of the deck: $thrown", thrown)
        val state = deck.state()
        assertFalse("it still says it is playing", state.playing)
        assertEquals(TroubleKind.COULD_NOT_PLAY, state.trouble?.kind)
        assertEquals("the problem names the item whose start failed", failing, state.trouble?.itemId)

        failingItem = null
        val played = player.requests.size
        deck.control(TargetControl(TargetAction.JUMP, index = state.entries.indexOfFirst { it.item.itemId == failing }))
        assertEquals("the deck plays again once the item can be looked up", played + 1, player.requests.size)
        assertTrue(deck.state().playing)
    }

    @Test
    fun `Next onto an item whose start throws is a visible problem, not a thrown error`() = runBlocking {
        val deck = playingAB()

        assertSurvives(deck, "b") { deck.control(TargetControl(TargetAction.NEXT)) }
    }

    @Test
    fun `the problem names the item whose start threw, not the one the start began at`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf("a", "b", "c").map(::podcastItem), QueueMode.REPLACE))
        unplayableItem = "b"
        failingItem = "c"

        deck.control(TargetControl(TargetAction.NEXT))

        assertEquals(TroubleKind.COULD_NOT_PLAY, deck.state().trouble?.kind)
        assertEquals("c is the item that threw (b was only passed over)", "c", deck.state().trouble?.itemId)
    }

    @Test
    fun `Play from the saved place of an item whose start throws is a visible problem`() = runBlocking {
        val deck = playingAB()
        deck.control(TargetControl(TargetAction.STOP))

        assertSurvives(deck, "a") { deck.control(TargetControl(TargetAction.PLAY)) }
    }

    @Test
    fun `changing the sound when the restart throws is a visible problem`() = runBlocking {
        val deck = playingAB()

        assertSurvives(deck, "a") {
            deck.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(skipSilence = true)))
        }
    }

    @Test
    fun `removing the playing item when the one that takes its place throws is a visible problem`() = runBlocking {
        val deck = playingAB()

        assertSurvives(deck, "b") { deck.control(TargetControl(TargetAction.REMOVE, index = 0)) }
    }

    @Test
    fun `removing the playing item by id when the one that takes its place throws is a visible problem`() =
        runBlocking {
            val deck = playingAB()

            assertSurvives(deck, "b") {
                deck.control(TargetControl(TargetAction.REMOVE, itemIds = listOf("a"), stopIfCurrent = false))
            }
        }
}
