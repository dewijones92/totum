package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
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

class TargetDeckSpeakerLinkTest {

    private class SinkLink(var sink: String? = "bar-sink") : TargetLink {
        var sinkUp = false
        var connects = 0
        override val checkedWhileHeld: Boolean get() = true

        override suspend fun connect(): String? {
            connects++
            sinkUp = sink != null
            return sink
        }

        override suspend fun release() {
            sinkUp = false
        }

        override suspend fun presence(): LinkPresence = if (sinkUp) LinkPresence.Present else LinkPresence.Gone

        fun drop() {
            sinkUp = false
        }
    }

    private val player = RecordingPlayer()
    private val link = SinkLink()
    private val dir = Files.createTempDirectory("speaker-link").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private var now = 1_000_000L

    private fun deck() = TargetDeck(speaker("bar"), player, link, sounds, dir.resolve("bar.json"), clock = { now })

    private fun send(id: String) = TargetQueueRequest(listOf(podcastItem(id)), QueueMode.REPLACE)

    private suspend fun TargetDeck.pausedAt(placeMs: Long) {
        enqueue(send("a"))
        player.positionMs = placeMs
        control(TargetControl(TargetAction.PAUSE))
    }

    @Test
    fun `waking a speaker that is not connected still says it could not be reached`() =
        runBlocking {
            link.sink = null
            val deck = deck()

            val state = deck.control(TargetControl(TargetAction.WAKE))

            assertEquals(TroubleKind.NOT_CONNECTED, state.trouble?.kind)
            assertTrue("a problem is shown: ${state.problem}", state.problem?.contains("Couldn't reach") == true)
        }

    @Test
    fun `a play after a long pause relinks a speaker that dropped, and restarts the player at the place`() =
        runBlocking {
            val deck = deck()
            deck.pausedAt(28_000)
            link.drop()

            val state = deck.control(TargetControl(TargetAction.PLAY))

            assertEquals("the link was made again", 2, link.connects)
            assertEquals("the player was started afresh, not unpaused", 2, player.requests.size)
            assertEquals(28_000L, player.requests.last().startAtMs)
            assertTrue(state.playing)
            assertTrue(state.linked)
            assertNull(state.problem)
        }

    @Test
    fun `a play after a pause leaves a speaker that is still there alone and just unpauses`() = runBlocking {
        val deck = deck()
        deck.pausedAt(28_000)

        val state = deck.control(TargetControl(TargetAction.PLAY))

        assertEquals(1, link.connects)
        assertEquals(1, player.requests.size)
        assertFalse(player.paused)
        assertTrue(state.playing)
    }

    @Test
    fun `a play after a pause says the speaker is not connected when it will not come back, and plays nothing`() =
        runBlocking {
            val deck = deck()
            deck.pausedAt(28_000)
            link.drop()
            link.sink = null

            val state = deck.control(TargetControl(TargetAction.PLAY))

            assertFalse(state.playing)
            assertEquals(TroubleKind.NOT_CONNECTED, state.trouble?.kind)
            assertEquals("no player was started into nothing", 1, player.requests.size)
            assertEquals(28_000L, state.positionMs)
        }

    @Test
    fun `a speaker whose sink goes while playing stops being reported as playing once it stays gone`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        player.positionMs = 5_000
        link.drop()

        deck.watch()
        assertTrue("one missing look is not enough", deck.state().playing)
        deck.watch()

        val state = deck.state()
        assertFalse(state.playing)
        assertEquals(TroubleKind.NOT_CONNECTED, state.trouble?.kind)
        assertEquals("📶 Couldn't reach LG soundbar: it's off or out of range", state.problem)
        assertTrue(player.stopped)
        assertEquals(5_000L, state.positionMs)
    }

    @Test
    fun `a sink that comes back between looks is not a lost speaker`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))

        link.drop()
        deck.watch()
        link.sinkUp = true
        deck.watch()
        link.drop()
        deck.watch()

        assertTrue(deck.state().playing)
        assertNull(deck.state().problem)
    }

    @Test
    fun `mpv failing to open the audio output at the start is tried once more after the link is made again`() =
        runBlocking {
            val deck = deck()
            deck.enqueue(send("a"))
            link.drop()
            player.audioOutputFailed = true

            deck.ended(failed = true)

            val state = deck.state()
            assertEquals("the link was made again", 2, link.connects)
            assertEquals("the item was started a second time", 2, player.requests.size)
            assertTrue(state.playing)
            assertNull(state.problem)
        }

    @Test
    fun `an audio output that fails again straight after the retry is not retried a third time`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        link.drop()
        player.audioOutputFailed = true
        deck.ended(failed = true)
        link.drop()

        deck.ended(failed = true)

        val state = deck.state()
        assertEquals(2, player.requests.size)
        assertFalse(state.playing)
        assertEquals(TroubleKind.NOT_CONNECTED, state.trouble?.kind)
    }

    @Test
    fun `a failure that is not the audio output failing is not retried`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        link.drop()
        player.audioOutputFailed = false

        deck.ended(failed = true)

        assertEquals(1, player.requests.size)
        assertFalse(deck.state().playing)
    }

    @Test
    fun `an audio output failure long after the start is a lost link, not a start to retry`() = runBlocking {
        val deck = deck()
        deck.enqueue(send("a"))
        now += 60_000
        link.drop()
        player.audioOutputFailed = true

        deck.ended(failed = true)

        assertEquals(1, player.requests.size)
        assertFalse(deck.state().playing)
    }
}
