package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.SleepKind
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetSleepAsk
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDeckBrokenOffPlaceTest {

    private val player = RecordingPlayer().apply { durationMs = 3_600_000 }
    private val dir = Files.createTempDirectory("deck-broken-off").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val forgotten = mutableListOf<String>()
    private val sounds = object : TargetSounds {
        override suspend fun urlFor(item: PlayableItem, picture: Boolean) = "https://sound/${item.item.id.value}"

        override fun forgetAddressOf(item: PlayableItem) {
            forgotten += item.item.id.value
        }
    }

    @After
    fun stop() = scope.cancel()

    private fun deck() =
        TargetDeck(speaker(), player, ConnectingLink(), sounds, dir.resolve("target-bar.json"), scope = scope)

    private suspend fun TargetDeck.send(
        vararg ids: String,
        startAtMs: Long? = null,
        shuffle: Boolean = false,
        places: Map<String, Long>? = null,
    ) {
        val items = ids.map { podcastItem(it) }
        enqueue(TargetQueueRequest(items, QueueMode.REPLACE, shuffle = shuffle, startAtMs = startAtMs, places = places))
    }

    private suspend fun TargetDeck.breaksOffAt(ms: Long) {
        player.positionMs = ms
        watch()
        player.positionMs = null
        ended(failed = true)
    }

    private suspend fun TargetDeck.tap(index: Int) = control(TargetControl(TargetAction.JUMP, index = index))

    private suspend fun TargetDeck.press(action: TargetAction) = control(TargetControl(action))

    private fun starts() = player.requests.map { it.itemId to it.startAtMs }

    private fun lastStart() = starts().last()

    @Test
    fun `an item that broke off starts from there when it is tapped again, and nothing starts by itself`() =
        runBlocking {
            val deck = deck()
            deck.send("a", "b")

            deck.breaksOffAt(2_400_000)
            assertEquals("the next one played", listOf("a" to 0L, "b" to 0L), starts())
            deck.tap(0)

            assertEquals("a" to 2_400_000L, lastStart())
        }

    @Test
    fun `an address that ran out is asked for anew once from its place, and then it is a failure`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        player.addressRanOut = true

        deck.breaksOffAt(2_400_000)

        assertEquals(listOf("a" to 0L, "a" to 2_400_000L), starts())
        assertEquals("what is held of it is not given again", listOf("a"), forgotten)
        assertTrue(deck.state().playing)
        assertNull(deck.state().problem)

        deck.breaksOffAt(2_400_000)

        assertEquals("the next one played", "b" to 0L, lastStart())
        assertEquals(listOf("a"), forgotten)
    }

    @Test
    fun `the place the player had is used when it can still say it`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        player.positionMs = 2_403_000

        deck.ended(failed = true)
        deck.tap(0)

        assertEquals("a" to 2_403_000L, lastStart())
    }

    @Test
    fun `Previous starts it from there too`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        deck.breaksOffAt(2_400_000)

        deck.press(TargetAction.PREVIOUS)

        assertEquals("a" to 2_400_000L, lastStart())
    }

    @Test
    fun `so does its turn in the queue`() = runBlocking {
        val deck = deck()
        deck.send("b", "a")
        deck.tap(1)
        deck.breaksOffAt(2_400_000)
        deck.press(TargetAction.PREVIOUS)
        assertEquals("b" to 0L, lastStart())

        deck.ended(failed = false)

        assertEquals("a" to 2_400_000L, lastStart())
    }

    @Test
    fun `the last item of the queue stops at its place, and Play goes on from there`() = runBlocking {
        val deck = deck()
        deck.send("a")

        deck.breaksOffAt(2_400_000)
        assertFalse(deck.state().playing)
        assertEquals("what the phone shows", 2_400_000L, deck.state().positionMs)
        assertEquals("nothing started by itself", 1, player.requests.size)
        deck.press(TargetAction.PLAY)

        assertEquals("a" to 2_400_000L, lastStart())
    }

    @Test
    fun `an item the sleep timer waited for goes on from there as well`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        deck.control(
            TargetControl(TargetAction.SLEEP, sleep = TargetSleepAsk(SleepKind.AFTER_ITEMS, itemIds = listOf("a"))),
        )

        deck.breaksOffAt(2_400_000)
        assertEquals("b was not started", 1, player.requests.size)
        deck.press(TargetAction.PLAY)

        assertEquals("a" to 2_400_000L, lastStart())
    }

    @Test
    fun `sent again by a phone that asks for the same as last time, it starts where it broke off`() = runBlocking {
        for (same in listOf(null, 600_000L)) {
            val deck = deck()
            deck.send("a", startAtMs = same)
            deck.breaksOffAt(2_400_000)

            deck.send("a", startAtMs = same)

            assertEquals("asked for $same both times", "a" to 2_400_000L, lastStart())
        }
    }

    @Test
    fun `a phone that asks for something else than last time wins`() = runBlocking {
        val asked = listOf(600_000L to 900_000L, null to 900_000L, 600_000L to null)
        for ((first, then) in asked) {
            val deck = deck()
            deck.send("a", startAtMs = first)
            deck.breaksOffAt(2_400_000)

            deck.send("a", startAtMs = then)

            assertEquals("asked for $first, then for $then", "a" to (then ?: 0L), lastStart())
        }
    }

    @Test
    fun `a phone that asks for the beginning gets it, also when it asked for the beginning last time`() = runBlocking {
        for (first in listOf(null, 0L, 600_000L)) {
            val deck = deck()
            deck.send("a", startAtMs = first)
            deck.breaksOffAt(2_400_000)

            deck.send("a", startAtMs = 0)

            assertEquals("asked for $first before", "a" to 0L, lastStart())
        }
    }

    @Test
    fun `finished on the phone since, it starts over, also with another queue in between`() = runBlocking {
        val noWord = emptyMap<String, Long>()
        for ((places, start) in listOf(noWord to 2_400_000L, mapOf("a" to 0L) to 0L)) {
            for (between in listOf(false, true)) {
                val first = deck()
                first.send("a", places = noWord)
                first.breaksOffAt(2_400_000)
                if (between) first.send("x")
                first.send("a", places = places)
                assertEquals("the first one, sent $places, between=$between", "a" to start, lastStart())

                val later = deck()
                later.send("b", "a", places = noWord)
                later.tap(1)
                later.breaksOffAt(2_400_000)
                if (between) later.send("x")
                later.send("b", "a", places = places)
                assertEquals(mapOf("a" to start).filterValues { it > 0 }, later.state().startsAt)
                later.tap(1)
                assertEquals("a later one, sent $places, between=$between", "a" to start, lastStart())
                later.ended(failed = false)
            }
        }
    }

    @Test
    fun `finished on the phone since, it starts over as the first of a shuffle too`() = runBlocking {
        val deck = deck()
        deck.send("a")
        deck.breaksOffAt(2_400_000)

        deck.send("a", shuffle = true, places = mapOf("a" to 0L))

        assertEquals("a" to 0L, lastStart())
    }

    @Test
    fun `heard again after it was finished and broken off again, it goes on from the new break`() = runBlocking {
        val deck = deck()
        deck.send("a")
        deck.breaksOffAt(2_400_000)
        deck.send("a", places = mapOf("a" to 0L))
        deck.breaksOffAt(1_200_000)

        deck.send("a", places = emptyMap())

        assertEquals("a" to 1_200_000L, lastStart())
    }

    @Test
    fun `what the phone asked for is still known after a second break`() = runBlocking {
        val deck = deck()
        deck.send("a", "b", startAtMs = 600_000)
        deck.breaksOffAt(2_400_000)
        deck.tap(0)
        deck.breaksOffAt(3_000_000)

        deck.send("a", startAtMs = 600_000)

        assertEquals("a" to 3_000_000L, lastStart())
    }

    @Test
    fun `a shuffle starts its first item where that broke off`() = runBlocking {
        val deck = deck()
        deck.send("a")
        deck.breaksOffAt(2_400_000)

        deck.send("a", shuffle = true)

        assertEquals("a" to 2_400_000L, lastStart())
    }

    @Test
    fun `once it has started from there, a later start is where it was left`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        deck.breaksOffAt(2_400_000)
        deck.tap(0)
        player.positionMs = 2_460_000
        deck.watch()
        deck.tap(1)

        deck.tap(0)

        assertEquals("a" to 2_460_000L, lastStart())
    }

    @Test
    fun `sought back to the beginning while it is stopped, Play starts it there`() = runBlocking {
        val deck = deck()
        deck.send("a")
        deck.breaksOffAt(2_400_000)

        deck.control(TargetControl(TargetAction.SEEK, positionMs = 0))
        deck.press(TargetAction.PLAY)

        assertEquals("a" to 0L, lastStart())
    }

    @Test
    fun `once it was played to its end the place is gone`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        deck.breaksOffAt(2_400_000)
        deck.tap(0)
        deck.ended(failed = false)

        deck.tap(0)

        assertEquals("a" to 0L, lastStart())
    }

    @Test
    fun `a sound that breaks off at the same place again starts from the beginning the time after`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        deck.breaksOffAt(2_400_000)
        deck.tap(0)
        deck.breaksOffAt(2_401_000)

        deck.tap(0)

        assertEquals("a" to 0L, lastStart())
    }

    @Test
    fun `a source that cannot be reached keeps the place however often it is tried`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        deck.breaksOffAt(2_400_000)
        player.sourceUnreachable = true
        repeat(2) {
            deck.tap(0)
            player.positionMs = null
            deck.ended(failed = true)
        }

        deck.tap(0)

        assertEquals("a" to 2_400_000L, lastStart())
    }

    private suspend fun TargetDeck.failsWithoutASound() {
        tap(0)
        player.positionMs = null
        ended(failed = true)
    }

    @Test
    fun `a speaker whose sound does not even begin keeps the place, as when the internet is down`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        deck.breaksOffAt(2_400_000)
        repeat(4) { deck.failsWithoutASound() }

        deck.tap(0)

        assertEquals("a" to 2_400_000L, lastStart())
    }

    @Test
    fun `after five starts without a sound it begins at the beginning`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        deck.breaksOffAt(2_400_000)
        repeat(5) { deck.failsWithoutASound() }

        deck.tap(0)

        assertEquals("a" to 0L, lastStart())
    }

    @Test
    fun `a sound that is cut short again before the deck read a place counts as heard`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        deck.breaksOffAt(2_400_000)
        player.soundCutShort = true
        deck.failsWithoutASound()

        deck.tap(0)

        assertEquals("a" to 0L, lastStart())
    }

    @Test
    fun `an item that broke off on its turn, and is then sent with a place of the phone's, starts at that`() =
        runBlocking {
            val deck = deck()
            deck.send("b", "a")
            deck.tap(1)
            deck.breaksOffAt(2_400_000)

            deck.send("a", startAtMs = 600_000)

            assertEquals("a" to 600_000L, lastStart())
        }

    @Test
    fun `a restart of the Pi keeps the place`() = runBlocking {
        val before = deck()
        before.send("a", "b")
        before.breaksOffAt(2_400_000)

        deck().tap(0)

        assertEquals("a" to 2_400_000L, lastStart())
    }

    @Test
    fun `the queue has the same revision after a break, so an Undo is still taken`() = runBlocking {
        val deck = deck()
        deck.send("a", "b")
        val before = deck.state().revision

        deck.breaksOffAt(2_400_000)

        assertEquals(before, deck.state().revision)
    }
}
