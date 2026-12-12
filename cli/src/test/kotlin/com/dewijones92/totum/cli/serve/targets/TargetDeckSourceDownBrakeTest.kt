package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckSourceDownBrakeTest {

    private val player = RecordingPlayer()
    private val link = ConnectingLink()
    private val dir = Files.createTempDirectory("deck-brake").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val stopped = "⚠️ Stopped after 3 items in a row could not be reached"

    private fun deck() = TargetDeck(speaker("bar"), player, link, sounds, dir.resolve("bar.json"))

    private suspend fun TargetDeck.playing(count: Int) {
        enqueue(TargetQueueRequest((0 until count).map { podcastItem("i$it") }, QueueMode.REPLACE))
    }

    private suspend fun TargetDeck.endsUnreachable() {
        player.sourceUnreachable = true
        player.failure = "its source could not be reached: the connection timed out after 20s"
        ended(failed = true)
    }

    private suspend fun TargetDeck.endsBroken() {
        player.sourceUnreachable = false
        player.failure = "the player exited with code 2"
        ended(failed = true)
    }

    private suspend fun TargetDeck.endsWell() {
        player.sourceUnreachable = false
        player.failure = null
        ended(failed = false)
    }

    @Test
    fun `three items in a row that cannot be reached stop the deck at the third and keep its place`() = runBlocking {
        val deck = deck()
        deck.playing(10)

        deck.endsUnreachable()
        deck.endsUnreachable()
        assertTrue("two in a row is not enough to stop it", deck.state().playing)
        deck.endsUnreachable()

        val state = deck.state()
        assertFalse(state.playing)
        assertEquals("the third failed item stays the place", 2, state.at)
        assertEquals(stopped, state.problem)
        assertEquals("nothing past the third was tried", 3, player.requests.size)
        assertEquals(10, state.entries.size)
    }

    @Test
    fun `the stop is one clear state, not a couldn't-play line for the last item`() = runBlocking {
        val deck = deck()
        deck.playing(5)

        repeat(3) { deck.endsUnreachable() }

        assertNull(deck.state().trouble)
        assertEquals(stopped, deck.state().problem)
    }

    @Test
    fun `an item that finishes well in between starts the count again`() = runBlocking {
        val deck = deck()
        deck.playing(10)

        deck.endsUnreachable()
        deck.endsUnreachable()
        deck.endsWell()
        deck.endsUnreachable()
        deck.endsUnreachable()

        assertTrue(deck.state().playing)
        assertEquals(5, deck.state().at)
    }

    @Test
    fun `a failure that is not about reaching the source breaks the run`() = runBlocking {
        val deck = deck()
        deck.playing(10)

        deck.endsUnreachable()
        deck.endsBroken()
        deck.endsUnreachable()
        deck.endsUnreachable()

        assertTrue(deck.state().playing)
    }

    @Test
    fun `any number of ordinary failures never trips it`() = runBlocking {
        val deck = deck()
        deck.playing(10)

        repeat(6) { deck.endsBroken() }

        assertTrue(deck.state().playing)
        assertEquals(6, deck.state().at)
    }

    @Test
    fun `asking to play again after the stop starts the count again and clears the notice`() = runBlocking {
        val deck = deck()
        deck.playing(10)
        repeat(3) { deck.endsUnreachable() }
        assertEquals(stopped, deck.state().problem)

        deck.control(TargetControl(TargetAction.PLAY))
        assertNull(deck.state().problem)
        assertTrue(deck.state().playing)
        assertEquals(2, deck.state().at)

        deck.endsUnreachable()
        deck.endsUnreachable()
        assertTrue("two more is not three in a row, the count began again", deck.state().playing)
        deck.endsUnreachable()
        assertFalse(deck.state().playing)
        assertEquals(stopped, deck.state().problem)
    }

    @Test
    fun `sending a new queue after the stop starts the count again`() = runBlocking {
        val deck = deck()
        deck.playing(10)
        repeat(3) { deck.endsUnreachable() }

        deck.playing(10)
        deck.endsUnreachable()
        deck.endsUnreachable()

        assertTrue(deck.state().playing)
        assertNull(deck.state().problem?.takeIf { it == stopped })
    }

    @Test
    fun `jumping to another item after the stop starts the count again`() = runBlocking {
        val deck = deck()
        deck.playing(10)
        repeat(3) { deck.endsUnreachable() }

        deck.control(TargetControl(TargetAction.JUMP, index = 7))
        deck.endsUnreachable()
        deck.endsUnreachable()

        assertTrue(deck.state().playing)
    }

    @Test
    fun `the last item of a short queue ending unreachable is the end, not a stop`() = runBlocking {
        val deck = deck()
        deck.playing(2)

        deck.endsUnreachable()
        deck.endsUnreachable()

        assertFalse(deck.state().playing)
        assertTrue(deck.state().problem!!.contains("Couldn't play"))
    }
}
