package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckPlaceCurrentAfterTest {

    private val player = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-current-after").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val file = dir.resolve("bar.json")

    private fun deck() = TargetDeck(speaker(), player, ConnectingLink(), sounds, file)

    private fun TargetDeck.order() = state().entries.map { it.item.itemId }

    private suspend fun TargetDeck.holding(vararg ids: String): TargetDeck = apply {
        enqueue(TargetQueueRequest(ids.map { podcastItem(it) }, QueueMode.REPLACE))
    }

    private suspend fun TargetDeck.playCurrentAfter(anchor: String, playing: String? = null) =
        control(TargetControl(TargetAction.PLACE_CURRENT_AFTER, itemId = anchor, playingId = playing))

    @Test
    fun `the playing item goes straight after the row and keeps playing`() = runBlocking {
        val deck = deck().holding("now", "x", "a", "y")

        val state = deck.playCurrentAfter("a", playing = "now")

        assertEquals(listOf("x", "a", "now", "y"), state.entries.map { it.item.itemId })
        assertEquals(2, state.at)
        assertEquals("now", state.current?.item?.itemId)
    }

    @Test
    fun `a row above the playing item takes it up`() = runBlocking {
        val deck = deck().holding("a", "x", "now")
        deck.control(TargetControl(TargetAction.JUMP, index = 2, itemId = "now"))
        val before = deck.state().at

        val state = deck.playCurrentAfter("a", playing = "now")

        assertEquals(2, before)
        assertEquals(listOf("a", "now", "x"), state.entries.map { it.item.itemId })
        assertEquals(1, state.at)
    }

    @Test
    fun `the new order is saved, so it survives the Pi restarting`() = runBlocking {
        deck().holding("now", "x", "a").playCurrentAfter("a", playing = "now")

        assertEquals(listOf("x", "a", "now"), deck().order())
    }

    @Test
    fun `an item the device no longer holds changes nothing`() = runBlocking {
        val deck = deck().holding("now", "a", "b")

        deck.playCurrentAfter("gone", playing = "now")

        assertEquals(listOf("now", "a", "b"), deck.order())
    }

    @Test
    fun `a phone that saw a different playing item is told its list is out of date and nothing moves`() = runBlocking {
        val deck = deck().holding("now", "a", "b")

        val stale = runCatching { deck.playCurrentAfter("b", playing = "something-else") }.exceptionOrNull()

        assertTrue("threw $stale", stale is StaleEdit)
        assertEquals(listOf("now", "a", "b"), deck.order())
    }

    @Test
    fun `a request with no row named changes nothing`() = runBlocking {
        val deck = deck().holding("now", "a", "b")

        deck.control(TargetControl(TargetAction.PLACE_CURRENT_AFTER))

        assertEquals(listOf("now", "a", "b"), deck.order())
    }
}
