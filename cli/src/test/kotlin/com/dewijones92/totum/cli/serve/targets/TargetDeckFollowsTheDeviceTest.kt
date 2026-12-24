package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.queue.QueueEdit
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckFollowsTheDeviceTest {

    private var now = 1_000_000L
    private val player = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-follows").toFile()
    private val reported = mutableListOf<String>()
    private val deck = TargetDeck(
        Target("lg-tv", "LG TV", TargetKind.TV),
        player,
        ConnectingLink(),
        TargetSounds { item, _ -> "https://sound/${item.item.id.value}" },
        dir.resolve("target-lg-tv.json"),
        reporter = ProgressReporter { entry, position, _, finished ->
            reported += "${entry.item.itemId}@$position finished=$finished"
        },
        ownerId = { "dewi" },
        clock = { now },
    )

    private suspend fun playingAt(placeMs: Long) {
        deck.enqueue(TargetQueueRequest(listOf(youtubeItem("aaaaaaaaaaa")), QueueMode.REPLACE, from = owner))
        now += 10_000
        player.positionMs = placeMs
        says(true)
        reported.clear()
    }

    private suspend fun says(playing: Boolean) {
        player.playsNow = playing
        deck.deviceSays(playing)
    }

    @Test
    fun `a pause from the TV's own remote shows as paused, keeps the place, and is never called stalled`() =
        runBlocking {
            playingAt(20_000)

            says(false)
            repeat(6) {
                now += 5_000
                deck.watch()
            }

            assertFalse(deck.state().playing)
            assertNull(deck.state().trouble)
            assertEquals(20_000L, deck.state().positionMs)
            assertEquals(listOf("aaaaaaaaaaa@20000 finished=false"), reported)
            assertFalse("the TV is not told to do what it already did", player.paused)
        }

    @Test
    fun `a resume from the TV's own remote shows as playing again`() = runBlocking {
        playingAt(20_000)
        says(false)
        now += 60_000

        says(true)

        assertTrue(deck.state().playing)
        assertNull(deck.state().trouble)
    }

    @Test
    fun `a pause whose message was missed is seen by the watch`() = runBlocking {
        playingAt(20_000)

        player.playsNow = false
        deck.watch()

        assertFalse(deck.state().playing)
    }

    @Test
    fun `a TV that is buffering is not paused`() = runBlocking {
        playingAt(20_000)

        player.playsNow = null
        deck.watch()

        assertTrue(deck.state().playing)
    }

    @Test
    fun `an answer from before a play on the phone does not pause it again`() = runBlocking {
        playingAt(20_000)
        deck.control(TargetControl(TargetAction.PAUSE))
        now += 60_000
        player.playsNow = false
        deck.control(TargetControl(TargetAction.PLAY))

        now += 1_000
        deck.watch()
        assertTrue("the TV has not answered yet", deck.state().playing)

        now += 60_000
        deck.watch()
        assertFalse("it never did resume, so say so", deck.state().playing)
    }

    @Test
    fun `a TV that reads paused while it loads is not paused`() = runBlocking {
        deck.enqueue(TargetQueueRequest(listOf(youtubeItem("aaaaaaaaaaa")), QueueMode.REPLACE, from = owner))
        now += 10_000
        player.positionMs = 0

        says(false)

        assertTrue(deck.state().playing)
    }

    @Test
    fun `removing what the TV's own remote paused starts nothing, and an undo gives back the item and its place`() =
        runBlocking {
            playingAt(20_000)
            deck.enqueue(TargetQueueRequest(listOf(youtubeItem("bbbbbbbbbbb")), QueueMode.END))
            says(false)

            val removed = deck.control(
                TargetControl(TargetAction.EDIT, edit = QueueEdit.Remove(listOf("aaaaaaaaaaa"))),
            )
            player.positionMs = null
            val undone = deck.control(TargetControl(TargetAction.UNDO, revision = removed.revision))

            assertFalse(removed.playing)
            assertEquals(listOf("bbbbbbbbbbb"), removed.entries.map { it.item.itemId })
            assertEquals("only the first item was ever sent to the TV", 1, player.requests.size)
            assertEquals("aaaaaaaaaaa", undone.current?.item?.itemId)
            assertEquals(20_000L, undone.positionMs)
            assertFalse(undone.playing)
        }

    private companion object {
        val owner = Requester("dewi", "Dewi's phone")
    }
}
