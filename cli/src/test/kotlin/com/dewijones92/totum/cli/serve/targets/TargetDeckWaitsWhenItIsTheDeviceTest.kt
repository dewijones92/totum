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

class TargetDeckWaitsWhenItIsTheDeviceTest {

    private val player = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-waits").toFile()
    private val sounds = TargetSounds { item, _ ->
        item.item.id.value.takeUnless { it.startsWith("gone") }?.let { "https://sound/$it" }
    }

    private fun deck() = TargetDeck(speaker("bar"), player, ConnectingLink(), sounds, dir.resolve("bar.json"))

    private suspend fun TargetDeck.playing(vararg ids: String) {
        enqueue(TargetQueueRequest(ids.map(::podcastItem), QueueMode.REPLACE))
    }

    private suspend fun TargetDeck.playsForAMinute() {
        player.positionMs = 60_000
        repeat(2) { state() }
    }

    private suspend fun TargetDeck.wouldNotPlay() {
        player.positionMs = null
        player.failure = "it cannot play this"
        ended(failed = true)
    }

    private fun tried() = player.requests.map { it.itemId }

    @Test
    fun `the first item failing is waited at, with its name and the reason`() = runBlocking {
        val deck = deck()
        deck.playing("a", "b", "c")

        deck.wouldNotPlay()

        val state = deck.state()
        assertEquals("nothing else was tried", listOf("a"), tried())
        assertFalse(state.playing)
        assertEquals(0, state.at)
        assertTrue(state.problem, state.problem!!.endsWith("a: it cannot play this"))
    }

    @Test
    fun `one item failing after something played is passed over and named, and the second in a row is waited at`() =
        runBlocking {
            val deck = deck()
            deck.playing("a", "b", "c", "d")
            deck.playsForAMinute()
            deck.control(TargetControl(TargetAction.NEXT))

            deck.wouldNotPlay()
            assertEquals(listOf("a", "b", "c"), tried())
            assertTrue(deck.state().playing)
            assertTrue(deck.state().problem, deck.state().problem!!.endsWith("b: it cannot play this"))

            deck.wouldNotPlay()
            assertEquals("d was not tried", listOf("a", "b", "c"), tried())
            assertFalse(deck.state().playing)
            assertEquals(2, deck.state().at)
        }

    @Test
    fun `a jump on an item that has not played yet does not count as played`() = runBlocking {
        val deck = deck()
        deck.playing("a", "b")
        deck.control(TargetControl(TargetAction.SEEK, positionMs = 1_200_000))
        player.positionMs = 1_200_000
        repeat(2) { deck.state() }

        deck.wouldNotPlay()

        assertEquals(listOf("a"), tried())
        assertFalse(deck.state().playing)
    }

    @Test
    fun `after a jump the device still counts as playing once it moves on from there`() = runBlocking {
        val deck = deck()
        deck.playing("a", "b")
        deck.control(TargetControl(TargetAction.SEEK, positionMs = 1_200_000))
        listOf(1_000L, 1_200_000L, 1_203_000L).forEach {
            player.positionMs = it
            deck.state()
        }

        deck.wouldNotPlay()

        assertEquals(listOf("a", "b"), tried())
        assertTrue(deck.state().playing)
    }

    @Test
    fun `an item that plays in between starts the count again`() = runBlocking {
        val deck = deck()
        deck.playing("a", "b", "c", "d")
        deck.playsForAMinute()
        deck.control(TargetControl(TargetAction.NEXT))
        deck.wouldNotPlay()
        deck.playsForAMinute()

        deck.wouldNotPlay()

        assertEquals(listOf("a", "b", "c", "d"), tried())
        assertTrue(deck.state().playing)
    }

    @Test
    fun `Play tries the item it waited at again, and waits again when it fails again`() = runBlocking {
        val deck = deck()
        deck.playing("a", "b")
        deck.wouldNotPlay()

        deck.control(TargetControl(TargetAction.PLAY))
        assertEquals(listOf("a", "a"), tried())
        assertNull(deck.state().problem)

        deck.wouldNotPlay()
        assertEquals(listOf("a", "a"), tried())
        assertFalse(deck.state().playing)
    }

    @Test
    fun `an item without a stream says nothing about the device and is passed over as before`() = runBlocking {
        val deck = deck()

        deck.playing("gone1", "gone2", "a", "b")

        assertEquals(listOf("a"), tried())
        assertTrue(deck.state().playing)
    }

    @Test
    fun `a source that cannot be reached is no fault of the device`() = runBlocking {
        val deck = deck()
        deck.playing("a", "b", "c")
        player.sourceUnreachable = true

        deck.wouldNotPlay()

        assertEquals(listOf("a", "b"), tried())
        assertTrue(deck.state().playing)
    }
}
