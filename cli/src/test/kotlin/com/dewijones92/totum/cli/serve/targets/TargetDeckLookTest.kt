package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetPlayLog
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.toLook
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.file.Files

class TargetDeckLookTest {

    private class AskedPlayer(val inner: RecordingPlayer = RecordingPlayer()) : TargetPlayer by inner {
        var placeAsked = 0
        var lengthAsked = 0
        override val positionMs: Long? get() = inner.positionMs.also { placeAsked++ }
        override val durationMs: Long? get() = inner.durationMs.also { lengthAsked++ }

        fun forget() {
            placeAsked = 0
            lengthAsked = 0
        }
    }

    private val player = AskedPlayer()
    private val dir = Files.createTempDirectory("deck-look").toFile()
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }
    private val deck = TargetDeck(speaker("bar"), player, ConnectingLink(), sounds, dir.resolve("bar.json"))

    private suspend fun queue(size: Int) =
        deck.enqueue(TargetQueueRequest((1..size).map { podcastItem("p$it") }, QueueMode.REPLACE))

    private fun rowsBuiltBy(block: () -> Unit): Long {
        val before = deck.rowsBuilt
        block()
        return deck.rowsBuilt - before
    }

    @Test
    fun `a look builds one row, however long the queue is`() = runBlocking {
        queue(QUEUE)

        val byLooks = rowsBuiltBy { repeat(LOOKS) { deck.look() } }
        val byStates = rowsBuiltBy { repeat(LOOKS) { deck.state() } }

        println("QUIETLOOPS rows built by $LOOKS looks at a queue of $QUEUE: whole state $byStates, look $byLooks")
        assertEquals(LOOKS.toLong(), byLooks)
        assertEquals(LOOKS.toLong() * QUEUE, byStates)
    }

    @Test
    fun `an empty device builds no row`() {
        assertEquals(0L, rowsBuiltBy { assertNull(deck.look().current) })
    }

    @Test
    fun `while it plays a look asks the player for its place once, and never for the length`() = runBlocking {
        queue(3)
        player.forget()

        deck.look()

        println("QUIETLOOPS one look asks the player: place ${player.placeAsked}, length ${player.lengthAsked}")
        assertEquals(1, player.placeAsked)
        assertEquals(0, player.lengthAsked)
    }

    @Test
    fun `a paused device is asked for the length too, because only that says it was played to its end`() = runBlocking {
        queue(3)
        deck.control(TargetControl(TargetAction.PAUSE))
        player.forget()

        assertEquals(60_000L, deck.look().durationMs)

        assertEquals(1, player.placeAsked)
        assertEquals(1, player.lengthAsked)
    }

    @Test
    fun `a look tells the journal the same as the whole state does`() = runBlocking {
        assertSameAsTheState("empty")
        queue(3)
        assertSameAsTheState("playing")
        deck.control(TargetControl(TargetAction.NEXT))
        assertSameAsTheState("the next one")
        player.inner.positionMs = 30_000
        deck.control(TargetControl(TargetAction.PAUSE))
        assertSameAsTheState("paused half way")
        player.inner.positionMs = 59_900
        assertSameAsTheState("paused at the end")
        deck.control(TargetControl(TargetAction.STOP))
        assertSameAsTheState("stopped")
    }

    private fun assertSameAsTheState(moment: String) {
        listOf(emptyMap<String, String>(), mapOf("bar" to "p1"), mapOf("bar" to "p2")).forEach { before ->
            val fromTheState = TargetPlayLog.seenIn(before, listOf(deck.state().toLook()))
            assertEquals("$moment, before=$before", fromTheState, TargetPlayLog.seenIn(before, listOf(deck.look())))
        }
    }

    private companion object {
        const val QUEUE = 500
        const val LOOKS = 100
    }
}
