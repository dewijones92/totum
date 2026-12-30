package com.dewijones92.totum.data.family

import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.queue.QueueEdit
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.fake.QueueEditCases
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.data.targets.TargetPower
import com.dewijones92.totum.data.targets.TargetsJson
import com.dewijones92.totum.playback.cast.family.FamilyDoor
import com.dewijones92.totum.playback.cast.tv.TvAnswer
import com.dewijones92.totum.playback.cast.tv.TvPairingShown
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.KSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A phone and a device with nothing but a table between them, on a clock that this test moves. */
@OptIn(ExperimentalCoroutinesApi::class)
class FamilyTabletTest {
    private class Table(private val most: Int = Int.MAX_VALUE) : FamilyRelayApi {
        val asks = ArrayDeque<PassedAsk>()
        val answers = mutableListOf<FamilyAnswer>()
        var once = ""
        var now: SealedState? = null
        var rows: SealedState? = null
        var watched = false
        var down = false
        var hangs = false
        var calls = 0
        var bytes = 0L
        var tooLarge = 0
        var toldAgoMs = 0L
        var tellTakesMs = 0L

        private fun <T> count(body: T, serializer: KSerializer<T>): Boolean {
            val size = TargetsJson.encodeToString(serializer, body).length
            calls++
            bytes += size
            return (size <= most).also { if (!it) tooLarge++ }
        }

        override suspend fun listen(listen: FamilyListen): HomeAnswer<FamilyHeard> {
            count(listen, FamilyListen.serializer())
            once = listen.once
            val until = listen.waitMs / STEP_MS
            repeat(until.toInt()) {
                if (down) return DOWN
                if (asks.isEmpty() && watched == listen.knowsWatched) delay(STEP_MS)
            }
            val passed = asks.toList().also { asks.clear() }
            return HomeAnswer.Ok(FamilyHeard(passed, watched, holdsState = now != null))
        }

        override suspend fun ask(ask: FamilyAsk): HomeAnswer<FamilyPassed> {
            val id = "ask-${answers.size}-${asks.size}-$calls"
            asks += PassedAsk(id, ask)
            repeat(100) {
                val answer = answers.firstOrNull { it.ask == id }
                if (answer != null) return HomeAnswer.Ok(FamilyPassed(FamilyPassed.How.ANSWERED, answer))
                delay(STEP_MS)
            }
            return HomeAnswer.Ok(FamilyPassed(FamilyPassed.How.NOT_FETCHED))
        }

        override suspend fun answer(answer: FamilyAnswer): HomeAnswer<FamilyOk> {
            count(answer, FamilyAnswer.serializer())
            answers += answer
            return HomeAnswer.Ok(FamilyOk())
        }

        override suspend fun tell(told: FamilyTold): HomeAnswer<FamilyOk> {
            if (hangs) awaitCancellation()
            if (down) return DOWN
            delay(tellTakesMs)
            if (!count(told, FamilyTold.serializer())) return HomeAnswer.No("too large", 413)
            now = told.now
            told.rows?.let { rows = it }
            return HomeAnswer.Ok(FamilyOk())
        }

        override suspend fun look(look: FamilyLook): HomeAnswer<FamilySights> {
            val asked = look.devices.single()
            val sent = rows?.takeIf { it.mark != asked.holds }
            return HomeAnswer.Ok(FamilySights(listOf(FamilySight(asked.device, 0, toldAgoMs, true, once, now, sent))))
        }
    }

    private val secret = "a secret of two"

    private inner class Two(
        scope: TestScope,
        val table: Table = Table(),
        val player: PretendPlayer = PretendPlayer(),
    ) {
        private val working = StandardTestDispatcher(scope.testScheduler)
        val controllers = AdoptedInMemory(listOf(Adopted("phone", "Phone", secret)))
        val phone = phoneNamed("phone", secret, scope)

        fun phoneNamed(id: String, secret: String, scope: TestScope) = FamilyPhone(
            { FamilyId(id, id) },
            table,
            AdoptedInMemory(listOf(Adopted("tablet", "Tablet", secret))),
            { scope.currentTime },
            working,
        )

        fun tablet(scope: TestScope, onShown: (TvPairingShown?) -> Unit = {}) = FamilyTablet(
            { FamilyId("tablet", "Tablet") },
            table,
            controllers,
            ControlledDevice(player),
            { scope.currentTime },
            working,
            onShown,
        )
    }

    @Test
    fun `an hour in which nobody looks is eighty short questions, and one line for each new item`() = runTest {
        val two = Two(this)
        val listening = launch { two.tablet(this@runTest).run(two.player.state) }
        advanceTimeBy(HOUR_MS)

        println("dewidebug an idle hour: ${two.table.calls} calls, ${two.table.bytes} bytes of ours")
        assertTrue("${two.table.calls} calls", two.table.calls in 75..85)
        assertTrue("${two.table.bytes} bytes", two.table.bytes < 20_000)

        val before = two.table.calls to two.table.bytes
        repeat(ITEMS) {
            two.player.jumpTo(two.player.now().queue.entries[it % 5].item.item.id)
            advanceTimeBy(HOUR_MS / ITEMS)
        }
        val calls = two.table.calls - before.first
        val bytes = two.table.bytes - before.second
        println("dewidebug an hour of $ITEMS new items: $calls calls, $bytes bytes of ours")
        assertTrue("$calls calls", calls <= 85 + ITEMS)
        assertTrue("$bytes bytes", bytes < 60_000)
        listening.cancel()
    }

    @Test
    fun `a list that something on the way does not let through is said to be too long, and is sent once`() = runTest {
        val many = List(1_000) { QueueEntry(QueueEditCases.playable("item-$it")) }
        val two = Two(this, Table(most = 1_500), PretendPlayer(QueueSnapshot(many, currentIndex = 0)))
        two.table.watched = true
        val listening = launch { two.tablet(this@runTest).run(two.player.state) }
        advanceTimeBy(60_000)

        val seen = two.phone.look().single()

        assertEquals("sent once, and not again", 1, two.table.tooLarge)
        assertTrue("${seen.problem}", seen.problem.orEmpty().startsWith("📦"))
        assertTrue(seen.entries.isEmpty())
        assertTrue("what it does is still seen", seen.playing)
        listening.cancel()
    }

    @Test
    fun `the newest picture wins after the app there started again, and an older one never comes back`() = runTest {
        val two = Two(this)
        val first = launch { two.tablet(this@runTest).run(two.player.state) }
        advanceTimeBy(1_000)
        two.phone.look()
        val old = two.table.now
        first.cancel()
        two.player.pause()
        val second = launch { two.tablet(this@runTest).run(two.player.state) }
        advanceTimeBy(1_000)

        assertFalse(two.phone.look().single().playing)
        two.table.now = old
        assertFalse("what an ended run said", two.phone.look().single().playing)
        second.cancel()
    }

    @Test
    fun `what changed while the home server could not be reached is told as soon as it can be`() = runTest {
        val two = Two(this)
        two.table.watched = true
        val listening = launch { two.tablet(this@runTest).run(two.player.state) }
        advanceTimeBy(5_000)
        assertTrue(two.phone.look().single().playing)

        two.table.down = true
        two.player.pause()
        advanceTimeBy(5_000)
        two.table.down = false
        advanceTimeBy(FamilyWire.IDLE_LISTEN_MS)

        assertFalse(two.phone.look().single().playing)
        listening.cancel()
    }

    @Test
    fun `ended on the device it counts at once, whether the phone can be told or not`() = runTest {
        val two = Two(this)
        val tablet = two.tablet(this)
        val listening = launch { tablet.run(two.player.state) }
        advanceTimeBy(1_000)
        two.phone.look()

        two.table.hangs = true
        val ending = launch { tablet.end() }
        advanceTimeBy(1)
        assertNull(tablet.controller)
        val late = two.phone.order("tablet") { FamilyOrder.Control(TargetControl(TargetAction.PAUSE)) }
        assertTrue("$late", late is HomeAnswer.No)
        assertTrue(two.player.now().playing)
        ending.cancel()
        listening.cancel()
    }

    @Test
    fun `when the device ends it the phone hears of it`() = runTest {
        val two = Two(this)
        val tablet = two.tablet(this)
        val listening = launch { tablet.run(two.player.state) }
        advanceTimeBy(1_000)
        assertEquals(1, two.phone.look().size)

        tablet.end()
        assertTrue(two.phone.look().isEmpty())
        listening.cancel()
    }

    @Test
    fun `a phone whose place another one took is told so, in the place of a queue that stands still`() = runTest {
        val two = Two(this)
        val listening = launch { two.tablet(this@runTest).run(two.player.state) }
        advanceTimeBy(1_000)
        assertEquals(two.player.ids, two.phone.look().single().entries.map { it.item.itemId })

        two.controllers.forget("phone")
        two.controllers.keep(Adopted("other", "Other", "another secret"))
        two.player.next()
        advanceTimeBy(10_000)

        val seen = two.phone.look().single()
        assertTrue("${seen.problem}", seen.problem.orEmpty().startsWith("🔒"))
        assertTrue(seen.entries.isEmpty())
        assertFalse(seen.playing)
        assertTrue(two.phone.isRefusedBy("tablet"))
        assertTrue("whoever is signed in can tell nonsense", two.phone.controls("tablet"))
        listening.cancel()
    }

    @Test
    fun `whoever agrees while the one before is being told gets the whole queue`() = runTest {
        val two = Two(this)
        var pin = ""
        val tablet = two.tablet(this) { shown -> if (shown is TvPairingShown.Pin) pin = shown.pin }
        two.table.watched = true
        val listening = launch { tablet.run(two.player.state) }
        advanceTimeBy(5_000)

        two.table.tellTakesMs = 2_000
        two.player.next()
        advanceTimeBy(1_500)
        tablet.door.open()
        val calls = FamilyDoor.callsTo("tablet") { path -> tablet.door.reply("other", path) }
        val asked = (calls.startPairing("other", "Other") as TvAnswer.Yes).value
        val agreed = (calls.finishPairing(asked, "other", pin) as TvAnswer.Yes).value
        advanceTimeBy(5_000)
        two.player.next()
        advanceTimeBy(5_000)

        val seen = two.phoneNamed("other", agreed, this).look().single()
        assertEquals(two.player.ids, seen.entries.map { it.item.itemId })
        listening.cancel()
    }

    @Test
    fun `what was told before they agreed says nothing, and an order that is refused does`() = runTest {
        val two = Two(this)
        val listening = launch { two.tablet(this@runTest).run(two.player.state) }
        advanceTimeBy(1_000)
        val stranger = two.phoneNamed("phone", "a guess", this)

        two.table.toldAgoMs = 500
        assertNull(stranger.look().single().problem)
        stranger.order("tablet") { FamilyOrder.Control(TargetControl(TargetAction.PAUSE)) }
        assertTrue(stranger.isRefusedBy("tablet"))

        two.table.toldAgoMs = 0
        assertNull(two.phone.look().single().problem)
        listening.cancel()
    }

    @Test
    fun `a stranger who keeps asking does not push the phone's own number out`() = runTest {
        val two = Two(this)
        val listening = launch { two.tablet(this@runTest).run(two.player.state) }
        advanceTimeBy(1_000)
        two.phone.look()
        val stranger = two.phoneNamed("phone", "a guess", this)
        repeat(50) {
            val refused = stranger.order("tablet") { FamilyOrder.Control(TargetControl(TargetAction.PAUSE)) }
            assertEquals(403, (refused as HomeAnswer.No).httpCode)
        }
        assertTrue("a stranger is given no number", two.table.answers.all { it.once.isEmpty() })
        assertTrue(two.player.now().playing)

        val asked = two.table.answers.size
        val done = two.phone.order("tablet") { FamilyOrder.Control(TargetControl(TargetAction.PAUSE)) }

        assertTrue("$done", done is HomeAnswer.Ok)
        assertEquals("the number it had was still good", 1, two.table.answers.size - asked)
        assertFalse(two.player.now().playing)
        listening.cancel()
    }

    @Test
    fun `after an order only the changed rows come back, and a device not heard for a minute is asleep`() = runTest {
        val two = Two(this)
        val listening = launch { two.tablet(this@runTest).run(two.player.state) }
        advanceTimeBy(1_000)
        two.phone.look()

        val done = two.phone.order("tablet") {
            FamilyOrder.Control(TargetControl(TargetAction.EDIT, edit = QueueEdit.Remove(listOf("c"))), it)
        }

        assertEquals(two.player.ids, (done as HomeAnswer.Ok).value.entries.map { it.item.itemId })
        assertEquals(TargetPower.ON, done.value.power)
        listening.cancel()
        two.phone.look()
        advanceTimeBy(61_000)
        assertEquals(TargetPower.ASLEEP, two.phone.stateOf(two.phone.devices().single()).power)
        assertNull(done.value.problem)
    }

    private companion object {
        val DOWN = HomeAnswer.No("no way there", null)
        const val STEP_MS = 100L
        const val HOUR_MS = 3_600_000L
        const val ITEMS = 15
    }
}
