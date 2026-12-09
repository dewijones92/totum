package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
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

class TargetDeckRunOutAndEndTest {

    private val player = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-run-out").toFile()
    private val tv = Target("lg-tv", "LG TV", TargetKind.TV)
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }

    private fun deck() = TargetDeck(tv, player, ConnectingLink(), sounds, dir.resolve("target-lg-tv.json"))

    @Test
    fun `a queue that ran out is still ran out after a restart, so End starts what is added`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(podcastItem("a")), QueueMode.REPLACE))
        deck.ended(failed = false)
        assertFalse("the queue ran out and the deck stopped", deck.state().playing)

        val restarted = deck()
        restarted.enqueue(TargetQueueRequest(listOf(podcastItem("b")), QueueMode.END))

        assertEquals("b", player.requests.last().itemId)
        assertTrue(restarted.state().playing)
    }

    @Test
    fun `an item that was only paused is still loaded after a restart, so End only queues`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(podcastItem("a")), QueueMode.REPLACE))
        deck.control(TargetControl(TargetAction.PAUSE))
        val startsBefore = player.requests.size

        val restarted = deck()
        restarted.enqueue(TargetQueueRequest(listOf(podcastItem("b")), QueueMode.END))

        assertEquals(startsBefore, player.requests.size)
        assertEquals(2, restarted.state().entries.size)
    }

    @Test
    fun `an old item ending while a start is waiting does not start a second time`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf(podcastItem("a")), QueueMode.REPLACE))
        val startsBefore = player.requests.size

        deck.accept(TargetQueueRequest(listOf(podcastItem("x")), QueueMode.REPLACE, startAtMs = 90_000))
        deck.ended(failed = false)
        deck.startPending()

        assertEquals("one start, not two", startsBefore + 1, player.requests.size)
        val request = player.requests.last()
        assertEquals("x", request.itemId)
        assertEquals(90_000L, request.startAtMs)
    }
}
