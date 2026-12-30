package com.dewijones92.totum.cli.serve.family

import com.dewijones92.totum.cli.testsupport.OwnedScope
import com.dewijones92.totum.cli.testsupport.RealGate
import com.dewijones92.totum.cli.testsupport.RealServe
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.family.AdoptedInMemory
import com.dewijones92.totum.data.family.ControlledDevice
import com.dewijones92.totum.data.family.FamilyAsk
import com.dewijones92.totum.data.family.FamilyId
import com.dewijones92.totum.data.family.FamilyListen
import com.dewijones92.totum.data.family.FamilyLook
import com.dewijones92.totum.data.family.FamilyPairing
import com.dewijones92.totum.data.family.FamilyPassed
import com.dewijones92.totum.data.family.FamilyPhone
import com.dewijones92.totum.data.family.FamilyRelayApi
import com.dewijones92.totum.data.family.FamilyRelayClient
import com.dewijones92.totum.data.family.FamilyTablet
import com.dewijones92.totum.data.family.FamilyTargets
import com.dewijones92.totum.data.family.FamilyTold
import com.dewijones92.totum.data.family.FromAfar
import com.dewijones92.totum.data.family.LookedAt
import com.dewijones92.totum.data.family.PretendPlayer
import com.dewijones92.totum.data.family.SealedState
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.TargetsClient
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetQueueRequest
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.playback.cast.family.FamilyNumbers
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import com.dewijones92.totum.playback.cast.tv.TvRefusal
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.rules.Timeout
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/** A phone and tablets with the code the app uses, the real token check, and `totum serve` as its own process. */
class AFamilyDeviceIsControlledThroughARealServerTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @get:Rule
    val timeout: Timeout = Timeout.seconds(TEST_S)

    private val token = "f".repeat(64)
    private val scope = OwnedScope()
    private lateinit var serve: RealServe
    private lateinit var gate: RealGate

    @Before
    fun start() {
        serve = RealServe(tmp.newFolder())
        gate = RealGate(tmp.newFolder(), token, mostBytes = NGINX_BYTES) { serve.port }
    }

    @After
    fun stop() {
        try {
            scope.shutDown()
        } finally {
            gate.stop()
            serve.stop()
        }
    }

    private fun relay(with: String = token) =
        FamilyRelayClient(OkHttpClient(), { "http://localhost:${gate.port}" }, { with })

    private inner class Tablet(val id: String, queue: QueueSnapshot = QueueEditCases.start) {
        val player = PretendPlayer(queue)
        val controllers = AdoptedInMemory()
        val later = AtomicLong()
        val did = CopyOnWriteArrayList<FromAfar>()

        @Volatile
        var pin: String? = null
        private var running: Job? = null
        val family = FamilyTablet(
            { FamilyId(id, "The $id") },
            relay(),
            controllers,
            ControlledDevice(player),
            elapsed = { System.nanoTime() / 1_000_000 + later.get() },
            onShown = { shown -> if (shown is TvPairingShown.Pin) pin = shown.pin },
            onOrder = { did += it },
        )

        fun listens() {
            running = scope.launch(Dispatchers.Default.limitedParallelism(1)) { family.run(player.state) }
        }

        suspend fun sleeps() {
            running?.cancelAndJoin()
        }
    }

    /** What passes between a phone and the server, for whoever wants to spoil or repeat it. */
    private class Passing(private val real: FamilyRelayApi) : FamilyRelayApi by real {
        val asked = CopyOnWriteArrayList<FamilyAsk>()

        @Volatile
        var spoil: (FamilyAsk) -> FamilyAsk = { it }

        override suspend fun ask(ask: FamilyAsk): HomeAnswer<FamilyPassed> = real.ask(spoil(ask).also { asked += it })
    }

    private inner class Phone(val id: String = "phone") {
        val passing = Passing(relay())
        val adopted = AdoptedInMemory()
        val family = FamilyPhone({ FamilyId(id, "The $id") }, passing, adopted)
        val pairing = FamilyPairing({ FamilyId(id, "The $id") }, passing, adopted)
        val targets = FamilyTargets(
            TargetsClient(OkHttpClient(), "http://localhost:${gate.port}", { token }),
            family,
        )

        suspend fun adopts(tablet: Tablet) {
            tablet.family.door.open()
            tablet.listens()
            val asked = eventually("a PIN") { pairing.askToControl(tablet.id) as? TvAnswer.Yes }.value
            val answer = pairing.finish(asked, FamilyId(tablet.id, "The ${tablet.id}"), "s-${tablet.id}", tablet.pin!!)
            assertEquals(TvAnswer.Yes(Unit), answer.answer)
            tablet.family.door.shut()
        }

        suspend fun sees(id: String): TargetState? =
            (targets.targets() as HomeAnswer.Ok).value.targets.firstOrNull { it.target.id == id }

        suspend fun does(id: String, action: TargetAction, itemId: String? = null, positionMs: Long? = null) =
            targets.control(id, TargetControl(action, itemId = itemId, positionMs = positionMs))

        suspend fun edits(id: String, edit: QueueEdit) =
            targets.control(id, TargetControl(TargetAction.EDIT, edit = edit))

        suspend fun sends(id: String, mode: QueueMode, vararg items: String) =
            targets.queue(id, TargetQueueRequest(items.map { QueueEditCases.playable(it).toBackup() }, mode))
    }

    private suspend fun <T : Any> eventually(what: String, look: suspend () -> T?): T = try {
        withTimeout(PATIENCE_MS) {
            var found = look()
            while (found == null) {
                delay(LOOK_AGAIN_MS)
                found = look()
            }
            found
        }
    } catch (failure: kotlinx.coroutines.TimeoutCancellationException) {
        throw AssertionError("$what never came. The server said: ${serve.log().takeLast(LOG_CHARS)}", failure)
    }

    private fun TargetState.ids() = entries.map { it.item.itemId }

    private fun HomeAnswer<TargetState>.ok(): TargetState = when (this) {
        is HomeAnswer.Ok -> value
        is HomeAnswer.No -> throw AssertionError("$this. The server said: ${serve.log().takeLast(LOG_CHARS)}")
    }

    private fun HomeAnswer<TargetState>.code() = (this as HomeAnswer.No).httpCode

    @Test
    fun `a phone agrees with a tablet by its PIN, sees its queue and changes what it plays`() = runBlocking {
        val tablet = Tablet("tablet")
        val phone = Phone()
        phone.adopts(tablet)

        val seen = eventually("the queue") { phone.sees("tablet")?.takeIf { it.entries.isNotEmpty() } }
        assertEquals(QueueEditCases.start.entries.map { it.item.item.id.value }, seen.ids())
        assertEquals(TargetKind.OWN_DEVICE to TargetPower.ON, seen.target.kind to seen.power)
        assertEquals("b1", seen.current?.item?.itemId)
        assertTrue(seen.playing)

        assertFalse(phone.does("tablet", TargetAction.PAUSE).ok().playing)
        assertEquals("b2", phone.does("tablet", TargetAction.NEXT).ok().current?.item?.itemId)
        assertEquals("e", phone.does("tablet", TargetAction.JUMP, itemId = "e").ok().current?.item?.itemId)
        assertEquals("d2", phone.does("tablet", TargetAction.PREVIOUS).ok().current?.item?.itemId)
        assertTrue(phone.does("tablet", TargetAction.SEEK, positionMs = 42_000).ok().positionMs >= 42_000)
        assertEquals("a b1 b2 c d1 d2 e x".split(' '), phone.sends("tablet", QueueMode.END, "x").ok().ids())
        assertEquals("a b1 b2 c d1 d2 y e x".split(' '), phone.sends("tablet", QueueMode.NEXT, "y").ok().ids())
        assertEquals("a b1 b2 c d1 d2 y e".split(' '), phone.edits("tablet", QueueEdit.Remove(listOf("x"))).ok().ids())
        assertEquals("z", phone.sends("tablet", QueueMode.PLAY, "z").ok().current?.item?.itemId)
        assertEquals(tablet.player.ids, phone.sees("tablet")?.ids())
        assertEquals(409, phone.does("tablet", TargetAction.JUMP, itemId = "gone").code())

        tablet.player.jumpTo(QueueEditCases.playable("a").item.id)
        eventually("what was chosen there") { phone.sees("tablet")?.takeIf { it.current?.item?.itemId == "a" } }

        phone.family.end("tablet")
        assertNull(phone.sees("tablet"))
        assertNull(tablet.family.controller)
        assertTrue(tablet.did.last() is FromAfar.LetGo)
        assertFalse("nothing readable passed by", serve.log().contains("The tablet"))
    }

    @Test
    fun `nobody can agree with a tablet whose page is not open, or without its PIN`() = runBlocking {
        val tablet = Tablet("tablet")
        val phone = Phone()
        tablet.family.door.open()
        tablet.listens()
        val asked = eventually("a PIN") { phone.pairing.askToControl("tablet") as? TvAnswer.Yes }.value
        val wrong = if (tablet.pin == "000000") "000001" else "000000"

        val refused = phone.pairing.finish(asked, FamilyId("tablet", "The tablet"), null, wrong)
        assertEquals(TvRefusal.WRONG_PIN, (refused.answer as TvAnswer.No).why)
        tablet.family.door.shut()
        assertTrue(phone.pairing.askToControl("tablet") !is TvAnswer.Yes)

        assertNull(tablet.family.controller)
        assertTrue(phone.family.devices().isEmpty())
        val stranger = relay(with = "not-a-token").ask(FamilyAsk("tablet", "phone", "pair", parts = emptyList()))
        assertEquals(401, (stranger as HomeAnswer.No).httpCode)
    }

    @Test
    fun `after a wrong number the right one still counts, until there were three`() = runBlocking {
        val tablet = Tablet("tablet")
        val phone = Phone()
        val there = FamilyId("tablet", "The tablet")
        tablet.family.door.open()
        tablet.listens()
        val asked = eventually("a PIN") { phone.pairing.askToControl("tablet") as? TvAnswer.Yes }.value
        val right = tablet.pin!!
        val wrong = if (right == "000000") "000001" else "000000"

        val first = phone.pairing.finish(asked, there, null, wrong)
        assertEquals(TvAnswer.No(TvRefusal.WRONG_PIN, triesLeft = 2), first.answer)
        assertEquals("the same number is still shown", right, tablet.pin)
        val second = phone.pairing.finish(first.again!!, there, null, right)
        assertEquals(TvAnswer.Yes(Unit), second.answer)
        assertNull(second.again)
        assertEquals("phone", tablet.family.controller?.id)

        tablet.family.door.open()
        val again = eventually("a new PIN") { phone.pairing.askToControl("tablet") as? TvAnswer.Yes }.value
        val bad = if (tablet.pin == "000000") "000001" else "000000"
        val tries = generateSequence(phone.pairing.finish(again, there, null, bad)) { tried ->
            tried.again?.let { runBlocking { phone.pairing.finish(it, there, null, bad) } }
        }.toList()
        assertEquals(3, tries.size)
        assertEquals("no try is left", 0, (tries.last().answer as TvAnswer.No).triesLeft)
    }

    @Test
    fun `the server itself keeps nothing that is too large, too long around the letters, or not plain`() = runBlocking {
        val past = FamilyRelayClient(OkHttpClient(), { "http://localhost:${serve.port}" }, { token })
        fun code(answer: HomeAnswer<*>) = (answer as? HomeAnswer.No)?.httpCode
        val now = SealedState("s", listOf("now"))

        assertEquals(413, code(past.tell(FamilyTold("a", now, SealedState("r", listOf("x".repeat(NGINX_BYTES)))))))
        assertEquals(400, code(past.listen(FamilyListen("a", once = "x".repeat(65), waitMs = 0))))
        assertEquals(400, code(past.listen(FamilyListen("a\nb", once = "n", waitMs = 0))))
        assertEquals(400, code(past.ask(FamilyAsk("", "b", "order", parts = listOf("x")))))
        assertEquals(400, code(past.tell(FamilyTold("a", SealedState("s", List(65) { "" })))))
        assertEquals(400, code(past.look(FamilyLook(List(41) { LookedAt("a") }))))
        assertEquals(null, code(past.tell(FamilyTold("a", now))))
        val seen = past.look(FamilyLook(listOf(LookedAt("a")))) as HomeAnswer.Ok
        assertEquals(now, seen.value.devices.single().now)
    }

    @Test
    fun `only what its own phone sealed, just now and for it alone, does anything`() = runBlocking {
        val tablet = Tablet("tablet")
        val other = Tablet("other")
        val phone = Phone()
        phone.adopts(tablet)
        phone.adopts(other)
        phone.does("tablet", TargetAction.PAUSE).ok()
        val before = tablet.player.now()

        val stranger = Phone("phone")
        stranger.adopted.keep(phone.adopted.all().first { it.id == "tablet" }.copy(secret = "a guess"))
        assertEquals("a signed-in device without the key", 403, stranger.does("tablet", TargetAction.PLAY).code())

        phone.passing.spoil = { ask ->
            val part = ask.parts.single()
            ask.copy(parts = listOf((if (part.first() == 'A') 'B' else 'A') + part.drop(1)))
        }
        assertEquals("a changed letter", 403, phone.does("tablet", TargetAction.PLAY).code())

        phone.passing.spoil = { it.copy(to = "tablet") }
        assertEquals("sealed for another tablet", 403, phone.does("other", TargetAction.PLAY).code())
        phone.passing.spoil = { it }
        assertEquals(before, tablet.player.now())

        phone.does("tablet", TargetAction.NEXT).ok()
        val used = phone.passing.asked.last()
        val again = (relay().ask(used) as HomeAnswer.Ok).value
        assertEquals("the same letter twice", "TOO_LATE", again.answer?.no)
        assertEquals("b2", tablet.player.current)

        phone.passing.asked.clear()
        tablet.later.addAndGet(FamilyNumbers.LAST_MS)
        assertEquals("c", phone.does("tablet", TargetAction.NEXT).ok().current?.item?.itemId)
        assertEquals("the old number was refused, and a new one asked for", 2, phone.passing.asked.size)
    }

    @Test
    fun `an order that comes too late is never done, and the phone says that it is asleep`() = runBlocking {
        val tablet = Tablet("tablet")
        val phone = Phone()
        phone.adopts(tablet)
        phone.does("tablet", TargetAction.PAUSE).ok()
        tablet.sleeps()
        val before = tablet.player.now()

        val answers = coroutineScope {
            List(2) { async { phone.does("tablet", TargetAction.PLAY) } }.awaitAll()
        }
        assertTrue("$answers", answers.all { (it as HomeAnswer.No).httpCode in setOf(410, 504) })
        tablet.listens()
        delay(LONG_ENOUGH_MS)

        assertEquals(before, tablet.player.now())
        assertTrue(phone.does("tablet", TargetAction.PLAY).ok().playing)
    }

    @Test
    fun `it goes on after the server was started again, and two changes at once are both made`() = runBlocking {
        val tablet = Tablet("tablet")
        val phone = Phone()
        phone.adopts(tablet)
        phone.does("tablet", TargetAction.PAUSE).ok()

        serve.restart()
        val again = Phone().also { it.adopted.keep(phone.adopted.all().single()) }
        val seen = eventually("the queue after a restart") { again.sees("tablet")?.takeIf { it.entries.isNotEmpty() } }
        assertEquals(tablet.player.ids, seen.ids())

        val both = coroutineScope {
            listOf(QueueEdit.Remove(listOf("c")), QueueEdit.Move("e", "a", after = false))
                .map { async { again.edits("tablet", it) } }.awaitAll()
        }
        both.forEach { it.ok() }
        assertEquals("e a b1 b2 d1 d2".split(' '), tablet.player.ids)
        assertEquals(tablet.player.ids, again.sees("tablet")?.ids())
    }

    @Test
    fun `a queue of thousands arrives whole, and more than fits is refused in words`() = runBlocking {
        val many = List(7_000) { QueueEntry(longRow("item-$it")) }
        val tablet = Tablet("tablet", QueueSnapshot(many, currentIndex = 0))
        val phone = Phone()
        phone.adopts(tablet)
        val seen = eventually("the long queue") { phone.sees("tablet")?.takeIf { it.entries.isNotEmpty() } }
        assertEquals(tablet.player.ids, seen.ids())
        assertEquals(tablet.player.ids.drop(1), phone.edits("tablet", QueueEdit.Remove(listOf("item-0"))).ok().ids())

        val sent = List(7_000) { longRow("new-$it").toBackup() }
        val after = phone.targets.queue("tablet", TargetQueueRequest(sent, QueueMode.END)).ok()
        assertEquals(13_999, after.entries.size)
        assertEquals(tablet.player.ids, after.ids())
        assertTrue("no request is over 900 KB: ${gate.largest}", gate.largest in 500_000..900_000)

        val tooMany = relay().ask(FamilyAsk("tablet", "phone", "order", "n", "b", listOf("a".repeat(9_000_000))))
        assertEquals(413, (tooMany as HomeAnswer.No).httpCode)
        val played = phone.sends("tablet", QueueMode.PLAY, "b").ok()
        assertEquals("the way is still open", "b", played.current?.item?.itemId)
    }

    /** As long as a real one, and as hard to make shorter: ids and addresses hardly ever repeat. */
    private fun longRow(id: String): PlayableItem {
        val words = Random(id.hashCode())
        fun letters(count: Int) = String(CharArray(count) { 'a' + words.nextInt(26) })
        val plain = QueueEditCases.playable(id)
        return plain.copy(
            item = plain.item.copy(
                title = List(9) { letters(6) }.joinToString(" "),
                author = letters(14),
                thumbnailUrl = HttpUrl.of("https://pictures.test/${letters(24)}/large.jpg"),
                mediaUrl = HttpUrl.of("https://feed.test/${letters(40)}.mp3"),
            ),
        )
    }

    private companion object {
        /** What nginx lets through when nobody told it otherwise. */
        const val NGINX_BYTES = 1024 * 1024
        const val TEST_S = 180L
        const val PATIENCE_MS = 40_000L
        const val LOOK_AGAIN_MS = 100L
        const val LONG_ENOUGH_MS = 3_000L
        const val LOG_CHARS = 4_000
    }
}
