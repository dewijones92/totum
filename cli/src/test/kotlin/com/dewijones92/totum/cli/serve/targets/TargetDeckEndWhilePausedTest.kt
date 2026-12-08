package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Requester
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckEndWhilePausedTest {

    private val player = RecordingPlayer()
    private val link = ConnectingLink()
    private val dir = Files.createTempDirectory("deck-end-paused").toFile()
    private val tv = Target("lg-tv", "LG TV", TargetKind.TV)
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val reported = mutableListOf<String>()
    private val reporter = ProgressReporter { entry, position, _, finished ->
        reported += "${entry.item.itemId}@$position finished=$finished"
    }

    private fun deck() = TargetDeck(
        tv,
        player,
        link,
        sounds,
        dir.resolve("target-lg-tv.json"),
        reporter = reporter,
        ownerId = { "dewi" },
    )

    private suspend fun TargetDeck.queueTwo() {
        val items = listOf(youtubeItem("aaaaaaaaaaa"), youtubeItem("bbbbbbbbbbb"))
        enqueue(TargetQueueRequest(items, QueueMode.REPLACE, from = owner))
    }

    @Test
    fun `an item that ends on the TV after the phone paused it is finished, reported and followed by the next`() =
        runBlocking {
            val deck = deck()
            deck.queueTwo()
            deck.control(TargetControl(TargetAction.PAUSE))
            reported.clear()
            player.positionMs = 59_000

            deck.ended(failed = false)

            assertEquals(listOf("aaaaaaaaaaa@60000 finished=true"), reported)
            assertEquals("the deck moved on to the second item", 1, deck.state().at)
            assertTrue("the next item plays", deck.state().playing)
        }

    @Test
    fun `a paused player that dies mid-item is not an end and the deck stays paused on it`() =
        runBlocking {
            val deck = deck()
            deck.queueTwo()
            deck.control(TargetControl(TargetAction.PAUSE))
            reported.clear()
            player.positionMs = 20_000

            deck.ended(failed = true)

            assertTrue("nothing is reported finished", reported.isEmpty())
            assertEquals("the deck stays on the first item", 0, deck.state().at)
            assertFalse("the deck stays paused", deck.state().playing)
            assertTrue("the device stays held", deck.state().linked)
            assertTrue("the failure is said", deck.state().problem != null)
            assertEquals("no second item was started", 1, player.requests.size)
        }

    @Test
    fun `a failed end while paused does not advance even when the player was at the end`() = runBlocking {
        val deck = deck()
        deck.queueTwo()
        deck.control(TargetControl(TargetAction.PAUSE))
        reported.clear()
        player.positionMs = 59_000

        deck.ended(failed = true)

        assertTrue(reported.isEmpty())
        assertEquals(0, deck.state().at)
        assertFalse(deck.state().playing)
        assertEquals(1, player.requests.size)
    }

    @Test
    fun `a clean end while paused that is nowhere near the length is not finished and does not advance`() =
        runBlocking {
            val deck = deck()
            deck.queueTwo()
            deck.control(TargetControl(TargetAction.PAUSE))
            reported.clear()
            player.positionMs = 20_000

            deck.ended(failed = false)

            assertTrue(reported.isEmpty())
            assertEquals(0, deck.state().at)
            assertFalse(deck.state().playing)
            assertTrue(deck.state().linked)
            assertEquals(1, player.requests.size)
        }

    @Test
    fun `the last item of a queue ending while the deck believed it paused is finished and the TV handed back`() =
        runBlocking {
            val deck = deck()
            deck.enqueue(TargetQueueRequest(listOf(youtubeItem("aaaaaaaaaaa")), QueueMode.REPLACE, from = owner))
            deck.control(TargetControl(TargetAction.PAUSE))
            reported.clear()
            player.positionMs = 59_000

            deck.ended(failed = false)

            assertEquals(listOf("aaaaaaaaaaa@60000 finished=true"), reported)
            assertFalse(deck.state().playing)
            assertFalse("the TV is handed back", deck.state().linked)
        }

    @Test
    fun `an end that arrives after the deck was stopped is stale and changes nothing`() = runBlocking {
        val deck = deck()
        deck.queueTwo()
        deck.control(TargetControl(TargetAction.STOP))
        reported.clear()

        deck.ended(failed = false)

        assertTrue(reported.isEmpty())
        assertFalse(deck.state().playing)
        assertEquals(0, deck.state().at)
    }

    @Test
    fun `an end that arrives after a restart, before anything was loaded, is stale and changes nothing`() =
        runBlocking {
            val first = deck()
            first.queueTwo()
            first.control(TargetControl(TargetAction.PAUSE))
            val again = deck()
            reported.clear()

            again.ended(failed = false)

            assertTrue(reported.isEmpty())
            assertFalse(again.state().playing)
        }

    private companion object {
        val owner = Requester("dewi", "Dewi's phone")
    }
}
