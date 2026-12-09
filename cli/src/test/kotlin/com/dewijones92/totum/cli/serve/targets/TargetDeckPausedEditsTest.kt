package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SoundSettings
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

class TargetDeckPausedEditsTest {

    private val player = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-paused-edits").toFile()
    private val tv = Target("lg-tv", "LG TV", TargetKind.TV)
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }

    private fun deck() = TargetDeck(tv, player, ConnectingLink(), sounds, dir.resolve("target-lg-tv.json"))

    private suspend fun TargetDeck.pausedOnThird(): TargetDeck {
        val ids = listOf("a", "b", "c", "d", "e")
        enqueue(TargetQueueRequest(ids.map(::podcastItem), QueueMode.REPLACE))
        control(TargetControl(TargetAction.JUMP, index = 2))
        player.positionMs = 5_000
        control(TargetControl(TargetAction.PAUSE))
        return this
    }

    private fun lastPlayed() = player.requests.last().itemId

    @Test
    fun `removing the item that is paused unloads it, and Play starts the one that followed it`() = runBlocking {
        val deck = deck().pausedOnThird()
        val startsBefore = player.requests.size

        deck.control(TargetControl(TargetAction.REMOVE, index = 2))
        assertTrue("the removed item is no longer loaded on the TV", player.stopped)
        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals("one new start", startsBefore + 1, player.requests.size)
        assertEquals("d", lastPlayed())
        assertEquals(0L, player.requests.last().startAtMs)
        assertTrue(deck.state().playing)
    }

    @Test
    fun `the same after a restart between the removal and Play`() = runBlocking {
        val deck = deck().pausedOnThird()
        deck.control(TargetControl(TargetAction.REMOVE, index = 2))

        val restarted = deck()
        restarted.control(TargetControl(TargetAction.PLAY))

        assertEquals("d", lastPlayed())
    }

    @Test
    fun `removing the paused item by id with stopIfCurrent unloads it and Play starts the next`() = runBlocking {
        val deck = deck().pausedOnThird()

        deck.control(TargetControl(TargetAction.REMOVE, itemIds = listOf("c"), stopIfCurrent = true))
        assertTrue(player.stopped)
        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals("d", lastPlayed())
    }

    @Test
    fun `removing the first item while paused on it and then Play starts the new first`() = runBlocking {
        val deck = deck()
        deck.enqueue(TargetQueueRequest(listOf("a", "b", "c").map(::podcastItem), QueueMode.REPLACE))
        deck.control(TargetControl(TargetAction.PAUSE))

        deck.control(TargetControl(TargetAction.REMOVE, index = 0))
        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals("b", lastPlayed())
    }

    @Test
    fun `removing a paused item that is not the current one leaves the player alone`() = runBlocking {
        val deck = deck().pausedOnThird()

        deck.control(TargetControl(TargetAction.REMOVE, index = 4))

        assertFalse(player.stopped)
        deck.control(TargetControl(TargetAction.PLAY))
        assertEquals("c", lastPlayed())
    }

    @Test
    fun `a sound change while paused is applied by the next Play, at the saved place`() = runBlocking {
        val deck = deck().pausedOnThird()
        val startsBefore = player.requests.size

        deck.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(skipSilence = true)))
        assertEquals("nothing is restarted while it is paused", startsBefore, player.requests.size)
        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals("Play restarts with the new sound", startsBefore + 1, player.requests.size)
        val request = player.requests.last()
        assertEquals("c", request.itemId)
        assertEquals(5_000L, request.startAtMs)
        assertTrue(request.sound.skipSilence)
        assertTrue(deck.state().playing)
    }

    @Test
    fun `Play after a pause with no sound change just resumes`() = runBlocking {
        val deck = deck().pausedOnThird()
        val startsBefore = player.requests.size

        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals(startsBefore, player.requests.size)
        assertFalse(player.paused)
    }

    @Test
    fun `a sound change that is changed back while paused does not restart on Play`() = runBlocking {
        val deck = deck().pausedOnThird()
        val startsBefore = player.requests.size

        deck.control(TargetControl(TargetAction.SOUND, sound = SoundSettings(skipSilence = true)))
        deck.control(TargetControl(TargetAction.SOUND, sound = SoundSettings()))
        deck.control(TargetControl(TargetAction.PLAY))

        assertEquals(startsBefore, player.requests.size)
    }
}
