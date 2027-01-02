package com.dewijones92.totum.cli.serve.family

import com.dewijones92.totum.data.family.FamilyAnswer
import com.dewijones92.totum.data.family.FamilyAsk
import com.dewijones92.totum.data.family.FamilyHeard
import com.dewijones92.totum.data.family.FamilyListen
import com.dewijones92.totum.data.family.FamilyLook
import com.dewijones92.totum.data.family.FamilyPassed
import com.dewijones92.totum.data.family.FamilyPassed.How
import com.dewijones92.totum.data.family.FamilyTold
import com.dewijones92.totum.data.family.FamilyWire
import com.dewijones92.totum.data.family.LookedAt
import com.dewijones92.totum.data.family.Piece
import com.dewijones92.totum.data.family.SealedState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.Timeout
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

class FamilyRelayTest {
    @get:Rule
    val timeout: Timeout = Timeout.seconds(60)

    private val later = AtomicLong()
    private val relay = FamilyRelay({ System.nanoTime() / 1_000_000 + later.get() }, listenMs = 400, askMs = 800)
    private val patient = FamilyRelay(listenMs = 20_000, askMs = 20_000)
    private val threads = Executors.newCachedThreadPool()

    @After
    fun stop() {
        threads.shutdownNow()
    }

    private fun <T> meanwhile(what: () -> T): Future<T> = threads.submit(Callable { what() })

    private fun <T> Future<T>.soon(): T = get(10, TimeUnit.SECONDS)

    private fun order(to: String = "tablet") =
        FamilyAsk(to, "phone", FamilyWire.ORDER, once = "n", back = "b", parts = listOf("sealed"))

    private fun FamilyRelay.look(holds: String? = null) =
        look(FamilyLook(listOf(LookedAt("tablet", holds)))).devices.single()

    private fun FamilyRelay.heard(): FamilyHeard {
        while (true) {
            val heard = listen(FamilyListen("tablet", "n", knowsWatched = true))
            if (heard.asks.isNotEmpty()) return heard
            Thread.sleep(5)
        }
    }

    @Test
    fun `an order goes to the device that listens, and its answer back to the one who asked`() {
        val listening = meanwhile { patient.heard() }
        while (!patient.look().listens) Thread.sleep(5)

        val asked = meanwhile { patient.ask(order()) }
        val passed = listening.soon().asks.single()
        assertEquals(order(), passed.ask)
        val answer = FamilyAnswer("tablet", passed.id, once = "n2", parts = listOf("done"))
        patient.answer(answer)

        assertEquals(FamilyPassed(How.ANSWERED, answer), asked.soon())
        assertEquals("n2", patient.look().once)
    }

    @Test
    fun `an order for a device that is not there is not kept`() {
        assertEquals(How.ASLEEP, relay.ask(order()).how)
        relay.listen(FamilyListen("tablet", "n"))
        later.addAndGet(FamilyWire.HEARD_WITHIN_MS)
        assertEquals(How.ASLEEP, relay.ask(order()).how)

        assertTrue(relay.listen(FamilyListen("tablet", "n")).asks.isEmpty())
    }

    @Test
    fun `an order that was not fetched in time never comes later`() {
        relay.listen(FamilyListen("tablet", "n"))

        assertEquals(How.NOT_FETCHED, relay.ask(order()).how)

        assertTrue(relay.listen(FamilyListen("tablet", "n", knowsWatched = true)).asks.isEmpty())
    }

    @Test
    fun `an order that was fetched and never answered is said to be that, and an answer after that is for nobody`() {
        relay.listen(FamilyListen("tablet", "n"))
        val asked = meanwhile { relay.ask(order()) }
        val passed = relay.heard().asks.single()

        assertEquals(How.UNANSWERED, asked.soon().how)
        relay.answer(FamilyAnswer("tablet", passed.id, once = "n3"))
        assertEquals("n3", relay.look().once)
    }

    @Test
    fun `an answer from another device is not taken for the one that was asked`() {
        listOf("tablet", "other").forEach { relay.listen(FamilyListen(it, "n")) }
        val asked = meanwhile { relay.ask(order()) }
        val passed = relay.heard().asks.single()

        relay.answer(FamilyAnswer("other", passed.id, once = "x", parts = listOf("forged")))

        assertEquals(How.UNANSWERED, asked.soon().how)
    }

    @Test
    fun `a look wakes the device that listens, and after half a minute without one it hears that nobody looks`() {
        val listening = meanwhile { patient.listen(FamilyListen("tablet", "n")) }
        while (!patient.look().listens && !listening.isDone) Thread.sleep(5)
        assertTrue(listening.soon().watched)

        relay.listen(FamilyListen("tablet", "n"))
        relay.look()
        later.addAndGet(FamilyWire.WATCHED_FOR_MS)
        assertFalse(relay.listen(FamilyListen("tablet", "n", knowsWatched = true)).watched)
    }

    @Test
    fun `a newer listening takes the place of an older one`() {
        patient.tell(FamilyTold("tablet", SealedState("s", listOf("now"))))
        patient.look()
        val older = meanwhile { patient.listen(FamilyListen("tablet", "old", knowsWatched = true)) }
        while (!patient.look().listens) Thread.sleep(5)
        val newer = meanwhile { patient.heard() }

        assertTrue(older.soon().asks.isEmpty())
        val asked = meanwhile { patient.ask(order()) }
        val passed = newer.soon().asks.single()
        patient.answer(FamilyAnswer("tablet", passed.id, once = "n"))
        assertEquals(How.ANSWERED, asked.soon().how)
    }

    @Test
    fun `the rows are sent once, and what plays every time`() {
        assertFalse(relay.listen(FamilyListen("tablet", "n")).holdsState)
        val rows = SealedState("r1", listOf("rows"), mark = "7")
        relay.tell(FamilyTold("tablet", SealedState("s1", listOf("now")), rows))
        relay.tell(FamilyTold("tablet", SealedState("s2", listOf("now, later"))))

        val first = relay.look()
        assertEquals("s2" to "r1", first.now?.once to first.rows?.once)
        val second = relay.look(holds = "7")
        assertEquals("s2", second.now?.once)
        assertNull(second.rows)
        assertTrue(relay.listen(FamilyListen("tablet", "n", knowsWatched = true)).holdsState)
        assertNull("nothing is known of a stranger", relay.look(FamilyLook(listOf(LookedAt("x")))).devices.single().now)
    }

    @Test
    fun `too many orders at once are turned away at once`() {
        relay.listen(FamilyListen("tablet", "n"))
        val asked = List(6) { meanwhile { relay.ask(order()).how } }.map { it.soon() }

        assertEquals("$asked", 2, asked.count { it == How.BUSY })
        assertEquals("$asked", 4, asked.count { it == How.NOT_FETCHED })
    }

    private fun rows(what: String) = SealedState(what, listOf(what.repeat(100)), mark = what)

    private fun FamilyRelay.rowsOf(id: String) = look(FamilyLook(listOf(LookedAt(id)))).devices.single().rows

    @Test
    fun `rows that come in pieces are there when all of them are, whatever their order, and not before`() {
        val now = SealedState("s", listOf("now"))
        fun tell(index: Int, part: String, letter: String = "l") = relay.tell(
            FamilyTold("tablet", now, SealedState("r", listOf(part), mark = "7"), Piece(letter, index, of = 3)),
        )

        tell(2, "c")
        tell(0, "a")
        tell(1, "x", letter = "another")
        assertNull(relay.look().rows)
        assertNull("and what plays goes with them", relay.look().now)
        tell(1, "b")
        assertEquals(listOf("a", "b", "c"), relay.look().rows?.parts)

        tell(0, "d", letter = "late")
        later.addAndGet(30_000)
        tell(1, "e", letter = "late")
        tell(2, "f", letter = "late")
        assertEquals("half a minute is too long", listOf("a", "b", "c"), relay.look().rows?.parts)
    }

    @Test
    fun `a letter has sixteen pieces at most, and of sixteen half letters the oldest makes room for the next`() {
        val now = SealedState("s", listOf("now"))
        fun tell(letter: Int, index: Int, of: Int) = relay.tell(
            FamilyTold("tablet", now, SealedState("r", listOf("$letter/$index")), Piece("$letter", index, of)),
        )

        repeat(17) { tell(letter = 99, index = it, of = 17) }
        assertNull(relay.look().rows)

        repeat(17) { tell(letter = it, index = 0, of = 2) }
        tell(letter = 0, index = 1, of = 2)
        assertNull("its first half is gone", relay.look().rows)
        tell(letter = 16, index = 1, of = 2)
        assertEquals(listOf("16/0", "16/1"), relay.look().rows?.parts)
    }

    @Test
    fun `forty devices are remembered, and the one heard longest ago makes room for the next`() {
        val now = SealedState("s", listOf("now"))
        repeat(40) { relay.tell(FamilyTold("device-$it", now)) }
        relay.tell(FamilyTold("device-0", now))
        relay.tell(FamilyTold("one-more", now))

        fun known(id: String) = relay.look(FamilyLook(listOf(LookedAt(id)))).devices.single().now != null
        val asked = listOf("device-0", "device-1", "device-2", "one-more")
        assertEquals(listOf(true, false, true, true), asked.map(::known))
    }

    @Test
    fun `an order in pieces is passed on once, whole`() {
        relay.listen(FamilyListen("tablet", "n"))
        val first = order().copy(parts = listOf("a"), piece = Piece("l", 0, 2))
        assertEquals(How.MORE, relay.ask(first).how)

        val asked = meanwhile { relay.ask(first.copy(parts = listOf("b"), piece = Piece("l", 1, 2))) }

        assertEquals(order().copy(parts = listOf("a", "b")), relay.heard().asks.single().ask)
        asked.soon()
    }

    @Test
    fun `all devices share one room, the oldest rows go first, and their device is asked for them again`() {
        val small = FamilyRelay(listenMs = 50, mostRows = 250)
        val now = SealedState("s", listOf("now"))
        small.tell(FamilyTold("a", now, rows("1")))
        Thread.sleep(5)
        small.tell(FamilyTold("b", now, rows("2")))
        assertTrue(small.listen(FamilyListen("a", "n")).holdsState)
        Thread.sleep(5)
        small.tell(FamilyTold("c", now, rows("3")))

        assertEquals(listOf(null, "2", "3"), listOf("a", "b", "c").map { small.rowsOf(it)?.mark })
        assertFalse(small.listen(FamilyListen("a", "n", knowsWatched = true)).holdsState)
        assertTrue(small.listen(FamilyListen("b", "n", knowsWatched = true)).holdsState)
        small.tell(FamilyTold("a", now, rows("4")))
        assertTrue(small.listen(FamilyListen("a", "n", knowsWatched = true)).holdsState)
    }

    @Test
    fun `eight wait at most, the next one to listen goes home at once, and an order is turned away`() {
        val waiting = List(8) { "device-$it" }.map { id ->
            patient.tell(FamilyTold(id, SealedState("s", listOf("now"))))
            assertFalse(patient.listens(id))
            meanwhile { patient.listen(FamilyListen(id, "n", knowsWatched = true)) }
                .also { while (!patient.listens(id)) Thread.sleep(5) }
        }

        assertTrue(meanwhile { patient.listen(FamilyListen("ninth", "n")) }.soon().asks.isEmpty())
        assertEquals(How.BUSY, meanwhile { patient.ask(order("device-0")) }.soon().how)
        assertFalse(waiting.any { it.isDone })
    }

    private fun FamilyRelay.listens(id: String) = look(FamilyLook(listOf(LookedAt(id)))).devices.single().listens

    @Test
    fun `letters that would take too much room are turned away`() {
        val small = FamilyRelay(listenMs = 50, askMs = 50, mostLetters = 250)
        small.listen(FamilyListen("tablet", "n"))
        val now = SealedState("s", listOf("now"))

        assertEquals(How.BUSY, small.ask(order().copy(parts = listOf("x".repeat(251)))).how)
        assertFalse(small.tell(FamilyTold("tablet", now, SealedState("r", listOf("x".repeat(251))))))
        assertTrue(small.tell(FamilyTold("tablet", now, rows("1"))))
    }
}
