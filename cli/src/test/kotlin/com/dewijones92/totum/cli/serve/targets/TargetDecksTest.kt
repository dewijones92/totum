package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.targets.KeepAwake
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TroubleKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class TargetDecksTest {

    private val dir = Files.createTempDirectory("decks").toFile()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var now = 1_000_000L
    private val sounds = TargetSounds { item, _ -> "https://sound/${item.item.id.value}" }

    private val bar = RecordingPlayer()
    private val barLink = ConnectingLink()
    private val tv = RecordingPlayer()
    private val tvLink = ConnectingLink("10.0.0.5")
    private var scans = 0

    private val speakers = TargetSource {
        scans++
        listOf(FoundTarget(speaker("bar")) { TargetKit(bar, barLink) })
    }
    private val televisions = TargetSource {
        listOf(FoundTarget(Target("lg", "LG TV", TargetKind.TV)) { TargetKit(tv, tvLink) })
    }

    @After
    fun stop() = scope.cancel()

    private fun decks(vararg sources: TargetSource) =
        TargetDecks(dir, scope, sounds, sources.toList(), clock = { now })

    private fun send(id: String) = TargetQueueRequest(listOf(podcastItem(id)), QueueMode.REPLACE)

    @Test
    fun `every source's targets are listed together, each with its own state`() = runBlocking {
        val decks = decks(speakers, televisions)

        val all = decks.all()

        assertEquals(listOf("bar", "lg"), all.map { it.target.id })
        assertEquals(listOf(TargetKind.SPEAKER, TargetKind.TV), all.map { it.target.kind })
    }

    @Test
    fun `a forgotten deck is made again from its saved queue the next time it is asked for`() = runBlocking {
        val decks = decks(speakers)
        val before = decks.deck("bar") ?: error("no bar")
        before.enqueue(send("a"))

        decks.forget("bar")
        val after = decks.deck("bar") ?: error("no bar")

        assertNotSame(before, after)
        assertEquals(listOf("a"), after.state().entries.map { it.item.itemId })
    }

    @Test
    fun `a target that is over leaves no saved queue, whether its deck is held or not`() = runBlocking {
        val saved = dir.resolve("target-bar.json")
        listOf(true, false).forEach { isHeld ->
            val decks = decks(speakers)
            (decks.deck("bar") ?: error("no bar")).enqueue(send("a"))
            assertTrue("it was saved", saved.exists())

            (if (isHeld) decks else decks(speakers)).forget("bar", over = "a visit is over")

            withTimeout(10_000) { while (saved.exists()) delay(20) }
            assertEquals(0, (decks(speakers).deck("bar") ?: error("no bar")).state().entries.size)
        }
    }

    @Test
    fun `a target whose stays each have their own queue starts empty at the next stay`() = runBlocking {
        var stay = "tv~1"
        val decks = decks(TargetSource { listOf(FoundTarget(speaker("tv"), stay) { TargetKit(bar, barLink) }) })
        val first = decks.deck("tv") ?: error("no tv")
        first.enqueue(send("a"))
        assertEquals(setOf("tv~1"), decks.queues)
        val aside = dir.resolve("target-tv~1.json.unreadable-5").apply { writeText("a") }

        stay = "tv~2"
        decks.sourcesChanged()
        val second = decks.deck("tv") ?: error("no tv")
        assertEquals(0, second.state().entries.size)
        second.enqueue(send("b"))
        decks.forget("tv~1", over = "that stay is over")
        withTimeout(10_000) { while (decks.queues != setOf("tv~2")) delay(20) }
        first.enqueue(send("c"))

        assertEquals(setOf("tv~2"), decks.queues)
        assertTrue("a copy that was put aside goes too", !aside.exists())
        assertSame(second, decks.deck("tv"))
        assertEquals(listOf("b"), second.state().entries.map { it.item.itemId })
    }

    @Test
    fun `forgetting a target nobody holds a deck for is harmless`() {
        decks(speakers).forget("nobody")
    }

    @Test
    fun `a deck keeps its queue between asks and each target has its own`() = runBlocking {
        val decks = decks(speakers, televisions)

        (decks.deck("bar") ?: error("no bar")).enqueue(send("a"))

        assertSame(decks.deck("bar"), decks.deck("bar"))
        val states = decks.all().associateBy { it.target.id }
        assertEquals(1, states.getValue("bar").entries.size)
        assertTrue(states.getValue("bar").playing)
        assertEquals(0, states.getValue("lg").entries.size)
        assertEquals(1, bar.requests.size)
        assertEquals(0, tv.requests.size)
    }

    @Test
    fun `asked for at the same moment, a target gets one deck and one kit`() = runBlocking {
        val kits = java.util.concurrent.atomic.AtomicInteger()
        val slow = TargetSource {
            listOf(
                FoundTarget(speaker("bar")) {
                    kits.incrementAndGet()
                    Thread.sleep(150)
                    TargetKit(bar, barLink)
                },
            )
        }
        val decks = decks(slow)

        val asked = (1..6).map { async(Dispatchers.Default) { decks.deck("bar") } }
            .map { it.await() }

        assertEquals("kits made: ${kits.get()}", 1, kits.get())
        assertTrue(asked.all { it === asked.first() })
    }

    @Test
    fun `a lost connection a player reports reaches its deck`() = runBlocking {
        val decks = decks(speakers)
        (decks.deck("bar") ?: error("no bar")).enqueue(send("a"))

        bar.onLost("the connection was LOST")
        repeat(100) { if (decks.all().single().trouble == null) Thread.sleep(50) }

        assertEquals(TroubleKind.NOT_CONNECTED, decks.all().single().trouble?.kind)
        assertEquals(false, decks.all().single().playing)
    }

    @Test
    fun `a target nobody found has no deck`() = runBlocking {
        assertNull(decks(speakers).deck("sofa"))
        assertNotNull(decks(speakers).deck("bar"))
    }

    @Test
    fun `a source that fails does not hide the targets of the others`() = runBlocking {
        val broken = TargetSource { error("bluetooth is off") }

        val all = decks(broken, televisions).all()

        assertEquals(listOf("lg"), all.map { it.target.id })
    }

    @Test
    fun `the sources are looked at once a minute, not on every ask`() = runBlocking {
        val decks = decks(speakers)

        decks.all()
        decks.all()
        now += 30_000
        decks.deck("bar")
        assertEquals(1, scans)

        now += 31_000
        decks.all()
        assertEquals(2, scans)
    }

    @Test
    fun `a player that says its item ended moves its deck on to the next`() = runBlocking {
        val decks = decks(speakers)
        val deck = decks.deck("bar") ?: error("no bar")
        deck.enqueue(TargetQueueRequest(listOf(podcastItem("a"), podcastItem("b")), QueueMode.REPLACE))

        bar.onEnded(false)

        repeat(100) {
            if (bar.requests.size < 2) Thread.sleep(20)
        }
        assertEquals(listOf("https://sound/a", "https://sound/b"), bar.requests.map { it.url })
    }
    private class CountingKeeper : TargetKeeper {
        @Volatile var beats = 0
        override val state: KeepAwake? = KeepAwake.KEPT
        override suspend fun beat(busy: Boolean): Boolean {
            beats++
            return false
        }
    }

    @Test
    fun `with keep awake on, decks exist without anyone asking, and each is given its beats`() = runBlocking {
        val keeper = CountingKeeper()
        val keptSource =
            TargetSource {
                listOf(
                    FoundTarget(speaker("mic")) { TargetKit(RecordingPlayer(), ConnectingLink(), keeper = keeper) }
                )
            }
        TargetDecks(dir, scope, sounds, listOf(keptSource), warmDecks = true, keepAwakeEveryMs = 20)

        val deadline = System.currentTimeMillis() + WAIT_MS
        while (keeper.beats < 2 && System.currentTimeMillis() < deadline) kotlinx.coroutines.delay(20)

        assertTrue("beats=${keeper.beats}", keeper.beats >= 2)
    }

    @Test
    fun `without keep awake nobody scans for targets on a timer`() = runBlocking {
        TargetDecks(dir, scope, sounds, listOf(speakers), keepAwakeEveryMs = 20)

        kotlinx.coroutines.delay(300)

        assertEquals(0, scans)
    }

    private companion object {
        const val WAIT_MS = 5_000L
    }
}
