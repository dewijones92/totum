package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.file.Files

class TargetDeckRestartPlaceTest {

    private val player = RecordingPlayer()
    private val dir = Files.createTempDirectory("deck-restart-place").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val tv = Target("lg-tv", "LG TV", TargetKind.TV)
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }

    @After
    fun stop() = scope.cancel()

    private fun deck() = TargetDeck(tv, player, ConnectingLink(), sounds, dir.resolve("target-lg-tv.json"))

    private suspend fun playingFilmAt(deck: TargetDeck, ms: Long) {
        deck.enqueue(TargetQueueRequest(listOf(podcastItem("film")), QueueMode.REPLACE))
        player.positionMs = ms
    }

    @Test
    fun `a paused film whose TV then switches off and reads 0 still saves the place it was paused at`() = runBlocking {
        val deck = deck()
        playingFilmAt(deck, 2_150_000)
        deck.control(TargetControl(TargetAction.PAUSE))

        player.positionMs = 0
        deck.control(TargetControl(TargetAction.VOLUME))

        assertEquals("what the phone is told", 2_150_000L, deck.state().positionMs)
        assertEquals("what a restart restores", 2_150_000L, deck().state().positionMs)
    }

    @Test
    fun `a TV that switches off mid-film and reads 0 does not take the place with it when the link is lost`() =
        runBlocking {
            val deck = deck()
            playingFilmAt(deck, 2_150_000)
            deck.tick()

            player.positionMs = 0
            deck.lost("the connection to LG TV was LOST")

            assertEquals(2_150_000L, deck.state().positionMs)
            assertEquals(2_150_000L, deck().state().positionMs)
        }

    @Test
    fun `the place is kept to within one watch tick, not one report tick, when the TV drops`() = runBlocking {
        val deck = deck()
        playingFilmAt(deck, 2_150_000)
        deck.watch()

        player.positionMs = 2_155_000
        deck.watch()
        player.positionMs = 0
        deck.lost("the connection to LG TV was LOST")

        assertEquals(2_155_000L, deck().state().positionMs)
    }

    @Test
    fun `a restart resumes the film from the saved place, not from 0`() = runBlocking {
        val deck = deck()
        playingFilmAt(deck, 2_150_000)
        deck.tick()

        val restarted = deck()
        player.requests.clear()
        restarted.control(TargetControl(TargetAction.PLAY))

        assertEquals(listOf(2_150_000L), player.requests.map { it.startAtMs })
    }

    @Test
    fun `a film that really is back at the start is not held at its old place`() = runBlocking {
        val deck = deck()
        playingFilmAt(deck, 2_150_000)
        deck.tick()

        player.positionMs = 0
        deck.control(TargetControl(TargetAction.SEEK, positionMs = 0))

        assertEquals(0L, deck.state().positionMs)
        assertEquals(0L, deck().state().positionMs)
    }

    @Test
    fun `a shutdown saves the last real place, the deck made after the restart resumes from it`() = runBlocking {
        val source = TargetSource { listOf(FoundTarget(tv) { TargetKit(player, ConnectingLink()) }) }
        val before = TargetDecks(dir, scope, sounds, listOf(source))
        val deck = before.deck("lg-tv") ?: error("no lg-tv")
        playingFilmAt(deck, 2_150_000)
        deck.watch()

        player.positionMs = 0
        before.saveAll("the process was told to stop")

        val after = TargetDecks(dir, scope, sounds, listOf(source))
        val restored = after.deck("lg-tv") ?: error("no lg-tv after the restart")
        assertEquals(2_150_000L, restored.state().positionMs)
        player.requests.clear()
        restored.control(TargetControl(TargetAction.PLAY))
        assertEquals(listOf(2_150_000L), player.requests.map { it.startAtMs })
    }

    @Test
    fun `a seek to zero naming the current item resets it and clears its saved place`() = runBlocking {
        val deck = deck()
        playingFilmAt(deck, 2_150_000)
        deck.tick()

        player.positionMs = 0
        deck.control(TargetControl(TargetAction.SEEK, positionMs = 0, itemId = "film"))

        assertEquals(0L, deck.state().positionMs)
        assertEquals(0L, deck().state().positionMs)
    }

    @Test
    fun `a seek to zero naming another queued item leaves the current item alone and clears that item's start place`() =
        runBlocking {
            val deck = deck()
            deck.enqueue(
                TargetQueueRequest(
                    listOf(podcastItem("first"), podcastItem("second")),
                    QueueMode.REPLACE,
                    places = mapOf("second" to 900_000L),
                ),
            )
            player.positionMs = 600_000
            deck.tick()
            player.seeks.clear()

            deck.control(TargetControl(TargetAction.SEEK, positionMs = 0, itemId = "second"))

            assertEquals(emptyList<Long>(), player.seeks)
            assertEquals(600_000L, deck.state().positionMs)
            assertEquals(null, deck.state().startsAt["second"])
        }

    @Test
    fun `a seek with no place names items that are to start at zero, and leaves the player alone`() = runBlocking {
        val deck = deck()
        deck.enqueue(
            TargetQueueRequest(
                listOf(podcastItem("first"), podcastItem("second"), podcastItem("third")),
                QueueMode.REPLACE,
                places = mapOf("second" to 900_000L, "third" to 800_000L),
            ),
        )
        player.positionMs = 600_000
        deck.tick()
        player.seeks.clear()

        deck.control(TargetControl(TargetAction.SEEK, itemIds = listOf("second")))

        assertEquals(emptyList<Long>(), player.seeks)
        assertEquals(600_000L, deck.state().positionMs)
        assertEquals(mapOf("third" to 800_000L), deck.state().startsAt)

        player.requests.clear()
        deck.control(TargetControl(TargetAction.NEXT))
        deck.control(TargetControl(TargetAction.NEXT))
        assertEquals("where the second and the third start", listOf(0L, 800_000L), player.requests.map { it.startAtMs })
    }
}
