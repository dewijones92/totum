package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckRevisionTest {

    private val player = RecordingPlayer()
    private val link = ConnectingLink()
    private val dir = Files.createTempDirectory("deck-revision").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private var now = 1_000_000L

    private fun deck() = TargetDeck(speaker("bar"), player, link, sounds, dir.resolve("bar.json"), clock = { now })

    private suspend fun TargetDeck.queue(vararg ids: String, mode: QueueMode = QueueMode.REPLACE) {
        enqueue(TargetQueueRequest(ids.map { podcastItem(it) }, mode))
    }

    @Test
    fun `a deck that holds entries has a revision`() = runBlocking {
        val deck = deck()
        deck.queue("a", "b")

        assertTrue(deck.state().revision > 0)
    }

    @Test
    fun `the revision does not move while only the place, the position or the sound change`() = runBlocking {
        val deck = deck()
        deck.queue("a", "b", "c")
        val before = deck.state().revision

        player.positionMs = 30_000
        deck.control(TargetControl(TargetAction.NEXT))
        deck.control(TargetControl(TargetAction.PAUSE))
        deck.control(TargetControl(TargetAction.VOLUME, volume = 30))

        assertEquals(before, deck.state().revision)
        assertEquals(before, deck.state().revision)
    }

    @Test
    fun `adding an item changes the revision`() = runBlocking {
        val deck = deck()
        deck.queue("a", "b")
        val before = deck.state().revision

        deck.queue("c", mode = QueueMode.END)

        assertNotEquals(before, deck.state().revision)
    }

    @Test
    fun `removing an item changes the revision`() = runBlocking {
        val deck = deck()
        deck.queue("a", "b", "c")
        val before = deck.state().revision

        deck.control(TargetControl(TargetAction.REMOVE, index = 2, itemId = "c"))

        assertNotEquals(before, deck.state().revision)
    }

    @Test
    fun `putting the same entries in another order changes the revision`() = runBlocking {
        val deck = deck()
        deck.queue("a", "b", "c")
        val before = deck.state().revision

        deck.queue("c", "b", "a")

        assertNotEquals(before, deck.state().revision)
    }

    @Test
    fun `a deck restarted later with the same entries does not repeat a revision the phone may still hold`() =
        runBlocking {
            val first = deck()
            first.queue("a", "b")
            first.queue("c", mode = QueueMode.END)
            val held = first.state().revision

            now += 60_000
            val restarted = deck()

            assertTrue("${restarted.state().revision} is above $held", restarted.state().revision > held)
        }
}
