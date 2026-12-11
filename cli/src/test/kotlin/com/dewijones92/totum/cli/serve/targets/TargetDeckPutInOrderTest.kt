package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class TargetDeckPutInOrderTest {

    private val player = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-in-order").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val file = dir.resolve("bar.json")

    private fun deck() = TargetDeck(speaker(), player, ConnectingLink(), sounds, file)

    private fun TargetDeck.order() = state().entries.map { it.item.itemId }

    private suspend fun TargetDeck.holding(vararg ids: String): TargetDeck = apply {
        enqueue(TargetQueueRequest(ids.map { podcastItem(it) }, QueueMode.REPLACE))
    }

    private suspend fun TargetDeck.putInOrder(vararg ids: String) =
        control(TargetControl(TargetAction.PLACE_IN_ORDER, itemIds = ids.toList()))

    @Test
    fun `the numbered items go straight after what the device is playing, in the order given`() = runBlocking {
        val deck = deck().holding("now", "a", "b", "c", "d")

        val state = deck.putInOrder("d", "b")

        assertEquals(listOf("now", "d", "b", "a", "c"), state.entries.map { it.item.itemId })
        assertEquals(0, state.at)
    }

    @Test
    fun `an item the device no longer holds is skipped and the rest are still placed`() = runBlocking {
        val deck = deck().holding("now", "a", "b")

        deck.putInOrder("b", "gone", "a")

        assertEquals(listOf("now", "b", "a"), deck.order())
    }

    @Test
    fun `the new order is saved, so it survives the Pi restarting`() = runBlocking {
        deck().holding("now", "a", "b", "c").putInOrder("c", "a")

        assertEquals(listOf("now", "c", "a", "b"), deck().order())
    }

    @Test
    fun `restoring the order the phone held puts the device back as it was`() = runBlocking {
        val deck = deck().holding("now", "a", "b", "c", "d")
        val before = deck.order()
        deck.putInOrder("d", "c")
        assertEquals(listOf("now", "d", "c", "a", "b"), deck.order())

        val state = deck.control(TargetControl(TargetAction.RESTORE_ORDER, itemIds = before))

        assertEquals(before, state.entries.map { it.item.itemId })
        assertEquals(0, state.at)
    }

    @Test
    fun `a put in order with no ids named changes nothing`() = runBlocking {
        val deck = deck().holding("now", "a", "b")

        deck.control(TargetControl(TargetAction.PLACE_IN_ORDER))

        assertEquals(listOf("now", "a", "b"), deck.order())
    }
}
