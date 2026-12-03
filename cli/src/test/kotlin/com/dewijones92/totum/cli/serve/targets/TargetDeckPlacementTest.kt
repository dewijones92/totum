package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.queue.PlayPlacement
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckPlacementTest {

    private val player = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-placement").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }

    private fun deck() = TargetDeck(speaker(), player, ConnectingLink(), sounds, dir.resolve("bar.json"))

    private fun TargetDeck.order() = state().entries.map { it.item.itemId }

    private suspend fun TargetDeck.send(mode: QueueMode, vararg ids: String, group: Pair<String, String>? = null) {
        enqueue(
            TargetQueueRequest(
                ids.map { podcastItem(it) },
                mode,
                groupId = group?.first,
                groupTitle = group?.second,
            ),
        )
    }

    private suspend fun playingDeck(): TargetDeck = deck().also { it.send(QueueMode.REPLACE, "now", "x", "y") }

    @Test
    fun `now puts a run straight after what is playing and plays it`() = runBlocking {
        val deck = playingDeck()
        player.requests.clear()

        deck.send(QueueMode.PLAY, "r1", "r2")

        assertEquals(listOf("now", "r1", "r2", "x", "y"), deck.order())
        assertEquals("the run starts at once", "https://sound/r1", player.requests.last().url)
    }

    @Test
    fun `after this one puts a run straight after what is playing without interrupting it`() = runBlocking {
        val deck = playingDeck()
        player.requests.clear()

        deck.send(QueueMode.NEXT, "r1", "r2")

        assertEquals(listOf("now", "r1", "r2", "x", "y"), deck.order())
        assertTrue("nothing new was started: ${player.requests.map { it.url }}", player.requests.isEmpty())
    }

    @Test
    fun `end of queue puts a run behind everything without interrupting what is playing`() = runBlocking {
        val deck = playingDeck()
        player.requests.clear()

        deck.send(QueueMode.END, "r1", "r2")

        assertEquals(listOf("now", "x", "y", "r1", "r2"), deck.order())
        assertTrue("nothing new was started: ${player.requests.map { it.url }}", player.requests.isEmpty())
    }

    @Test
    fun `after this one lands behind a play next chain and end of queue ignores it`() = runBlocking {
        val deck = playingDeck()
        deck.send(QueueMode.NEXT, "a")
        deck.send(QueueMode.NEXT, "b")

        deck.send(QueueMode.NEXT, "r1", "r2")
        deck.send(QueueMode.END, "e1")

        assertEquals(listOf("now", "a", "b", "r1", "r2", "x", "y", "e1"), deck.order())
    }

    @Test
    fun `a run keeps the order it was sent in and its group`() = runBlocking {
        val deck = playingDeck()

        deck.send(QueueMode.NEXT, "r3", "r1", "r2", group = "shuffle:podcast:pod" to "Shuffle")

        assertEquals(listOf("now", "r3", "r1", "r2", "x", "y"), deck.order())
        assertEquals(
            listOf(null, "shuffle:podcast:pod", "shuffle:podcast:pod", "shuffle:podcast:pod", null, null),
            deck.state().entries.map { it.groupId },
        )
    }

    @Test
    fun `a deck starts a run exactly when the shared placement rule says it does`() = runBlocking {
        PlayPlacement.entries.forEach { placement ->
            listOf(true, false).forEach { somethingPlaying ->
                val recording = RecordingPlayer()
                val deck = TargetDeck(
                    speaker(),
                    recording,
                    ConnectingLink(),
                    sounds,
                    dir.resolve("rule-$placement-$somethingPlaying.json"),
                )
                if (somethingPlaying) deck.send(QueueMode.REPLACE, "now", "x")
                recording.requests.clear()

                deck.send(placement.mode, "r1", "r2")

                assertEquals(
                    "$placement with somethingPlaying=$somethingPlaying",
                    placement.startsRun(somethingPlaying),
                    recording.requests.isNotEmpty(),
                )
            }
        }
    }

    private suspend fun pausedDeck(): TargetDeck = playingDeck().also {
        it.control(TargetControl(TargetAction.PAUSE))
        player.requests.clear()
    }

    @Test
    fun `after this one on a paused deck only queues the run and the deck stays paused`() = runBlocking {
        val deck = pausedDeck()

        deck.send(QueueMode.NEXT, "r1", "r2")

        assertEquals(listOf("now", "r1", "r2", "x", "y"), deck.order())
        assertTrue("nothing new was started: ${player.requests.map { it.url }}", player.requests.isEmpty())
        assertEquals("still paused", false, deck.state().playing)
        assertEquals("still on the paused item", 0, deck.state().at)
    }

    @Test
    fun `end of queue on a paused deck only queues the run and the deck stays paused`() = runBlocking {
        val deck = pausedDeck()

        deck.send(QueueMode.END, "r1", "r2")

        assertEquals(listOf("now", "x", "y", "r1", "r2"), deck.order())
        assertTrue("nothing new was started: ${player.requests.map { it.url }}", player.requests.isEmpty())
        assertEquals("still paused", false, deck.state().playing)
        assertEquals("still on the paused item", 0, deck.state().at)
    }

    @Test
    fun `now on a paused deck still starts the run`() = runBlocking {
        val deck = pausedDeck()

        deck.send(QueueMode.PLAY, "r1", "r2")

        assertEquals("https://sound/r1", player.requests.last().url)
        assertEquals(true, deck.state().playing)
    }

    @Test
    fun `a deck whose last item has ended counts as nothing loaded and starts an after or end run`() = runBlocking {
        listOf(QueueMode.NEXT, QueueMode.END).forEach { mode ->
            val recording = RecordingPlayer()
            val deck = TargetDeck(speaker(), recording, ConnectingLink(), sounds, dir.resolve("ended-$mode.json"))
            deck.send(QueueMode.REPLACE, "only")
            deck.ended(failed = false)
            assertEquals("$mode: the queue ran out", false, deck.state().playing)
            recording.requests.clear()

            deck.send(mode, "r1", "r2")

            assertEquals("$mode after the end", "https://sound/r1", recording.requests.single().url)
            assertEquals("$mode after the end", true, deck.state().playing)
        }
    }

    @Test
    fun `a paused deck follows the shared placement rule with something loaded`() = runBlocking {
        PlayPlacement.entries.forEach { placement ->
            val recording = RecordingPlayer()
            val deck = TargetDeck(speaker(), recording, ConnectingLink(), sounds, dir.resolve("paused-$placement.json"))
            deck.send(QueueMode.REPLACE, "now", "x")
            deck.control(TargetControl(TargetAction.PAUSE))
            recording.requests.clear()

            deck.send(placement.mode, "r1", "r2")

            assertEquals(
                "$placement on a paused deck",
                placement.startsRun(somethingPlaying = true),
                recording.requests.isNotEmpty(),
            )
        }
    }

    @Test
    fun `an idle deck starts the first item of a run for every placement`() = runBlocking {
        listOf(QueueMode.PLAY, QueueMode.NEXT, QueueMode.END).forEach { mode ->
            val idle = RecordingPlayer()
            val deck = TargetDeck(speaker(), idle, ConnectingLink(), sounds, dir.resolve("idle-$mode.json"))

            deck.send(mode, "r1", "r2")

            assertEquals("$mode on an idle deck", listOf("r1", "r2"), deck.order())
            assertEquals("$mode on an idle deck", "https://sound/r1", idle.requests.single().url)
        }
    }
}
