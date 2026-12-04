package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.cli.serve.speakers.BluezLink
import com.dewijones92.totum.cli.serve.speakers.Shell
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckSinkProbeTest {

    private class PactlShell : Shell {
        var sinks = SINK_LINE
        var failing = false
        var hangOnce: CompletableDeferred<Unit>? = null
        val linkAttempts = mutableListOf<String>()
        var linksOnConnect = true

        override suspend fun run(args: List<String>): String? {
            val line = args.joinToString(" ")
            return when {
                line == "pactl list short sinks" -> {
                    hangOnce?.also { hangOnce = null }?.await()
                    if (failing) null else sinks
                }
                line.startsWith("bluetoothctl connect") -> {
                    linkAttempts += line
                    if (linksOnConnect) sinks = SINK_LINE
                    "Connection successful"
                }
                else -> ""
            }
        }
    }

    private val shell = PactlShell()
    private val player = RecordingPlayer()
    private val link = BluezLink(MAC, shell, pollMs = 0, tries = 3)
    private val dir = Files.createTempDirectory("sink-probe").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private var now = 1_000_000L

    private fun deck() = TargetDeck(speaker("bar"), player, link, sounds, dir.resolve("bar.json"), clock = { now })

    private fun send(id: String) = TargetQueueRequest(listOf(podcastItem(id)), QueueMode.REPLACE)

    private suspend fun TargetDeck.playingA(): TargetDeck {
        enqueue(send("a"))
        player.positionMs = 28_000
        return this
    }

    @Test
    fun `a pactl that fails before a play is not a speaker that has gone`() = runBlocking {
        val deck = deck().playingA()
        deck.control(TargetControl(TargetAction.PAUSE))
        shell.failing = true

        val state = deck.control(TargetControl(TargetAction.PLAY))

        assertTrue("it still plays", state.playing)
        assertFalse("the player was not stopped and relinked", player.stopped)
        assertEquals("the player was only unpaused", 1, player.requests.size)
        assertEquals("no relink was tried", emptyList<String>(), shell.linkAttempts)
        assertNull(state.problem)
    }

    @Test
    fun `a pactl that fails on the watch is not a missing sink however often it fails`() = runBlocking {
        val deck = deck().playingA()
        shell.failing = true

        repeat(4) { deck.watch() }

        assertTrue("still playing: ${deck.state().problem}", deck.state().playing)
        assertFalse(player.stopped)
        assertNull(deck.state().problem)
    }

    @Test
    fun `a sink that pactl lists as missing is still a gone speaker, before a play and on the watch`() = runBlocking {
        val deck = deck().playingA()
        deck.control(TargetControl(TargetAction.PAUSE))
        shell.sinks = ""

        val state = deck.control(TargetControl(TargetAction.PLAY))

        assertEquals("the link was made again", listOf("bluetoothctl connect $MAC"), shell.linkAttempts)
        assertEquals("the player was started afresh at the place", 2, player.requests.size)
        assertEquals(28_000L, player.requests.last().startAtMs)
        assertTrue(state.playing)

        shell.sinks = ""
        deck.watch()
        assertTrue("one missing look is not enough", deck.state().playing)
        deck.watch()
        assertFalse(deck.state().playing)
    }

    @Test
    fun `a pactl that hangs on the watch does not hold the deck's lock`() = runBlocking {
        val deck = deck().playingA()
        val hang = CompletableDeferred<Unit>()
        shell.hangOnce = hang
        val watching = launch { deck.watch() }
        yield()

        val paused = withTimeoutOrNull(HANG_TEST_MS) { deck.control(TargetControl(TargetAction.PAUSE)) }

        assertNotNull("the deck answered while pactl was hanging", paused)
        assertFalse(paused!!.playing)
        hang.complete(Unit)
        watching.join()
        assertFalse("a probe that finished after the pause changed nothing", deck.state().playing)
        assertNull(deck.state().problem)
    }

    @Test
    fun `a missing look that was taken before the item was restarted is not counted against the new start`() =
        runBlocking {
            val deck = deck().playingA()
            val hang = CompletableDeferred<Unit>()
            shell.hangOnce = hang
            val watching = launch { deck.watch() }
            yield()
            now += 5_000
            val restarted = withTimeoutOrNull(HANG_TEST_MS) { deck.enqueue(send("b")) }
            shell.sinks = ""
            hang.complete(Unit)
            watching.join()
            assertNotNull("the deck took the new item while pactl was hanging", restarted)
            shell.sinks = SINK_LINE
            deck.watch()

            shell.sinks = ""
            deck.watch()

            assertTrue("one real missing look is not a lost speaker", deck.state().playing)
        }

    private companion object {
        const val MAC = "54:15:89:76:CD:A4"
        const val SINK_LINE = "7\tbluez_sink.54_15_89_76_CD_A4.a2dp_sink\tmodule-bluez5-device.c\n"
        const val HANG_TEST_MS = 2_000L
    }
}
