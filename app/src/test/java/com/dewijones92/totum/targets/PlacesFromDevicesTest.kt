package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.Chosen
import com.dewijones92.totum.playback.PlaybackProgressStore
import com.dewijones92.totum.playback.StoredPlace
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

internal class RowsInMemory(private val clock: () -> Long) : PlaybackProgressStore {
    private val rows = MutableStateFlow<Map<MediaItemId, StoredPlace>>(emptyMap())
    var broken = false
    var gate: CompletableDeferred<Unit>? = null

    fun put(id: String, state: PlayState) {
        rows.value += MediaItemId(id) to StoredPlace(state, clock())
    }

    override suspend fun resumePositionMs(itemId: MediaItemId): Long? =
        (playState(itemId) as? PlayState.InProgress)?.positionMs

    override suspend fun lastSavedAtEpochMs(itemId: MediaItemId): Long? = rows.value[itemId]?.savedAtEpochMs

    override suspend fun playState(itemId: MediaItemId): PlayState {
        check(!broken) { "the database is closed" }
        gate?.await()
        return rows.value[itemId]?.state ?: PlayState.Unplayed
    }

    override suspend fun savedPlaces(): Map<MediaItemId, StoredPlace> = rows.value

    override suspend fun save(itemId: MediaItemId, positionMs: Long, durationMs: Long?, chosen: Chosen) {
        if (positionMs < SHORT_REPLAY_MS && playState(itemId) == PlayState.Played) return
        put(itemId.value, PlayState.InProgress(positionMs, durationMs))
    }

    override fun observeStates(): Flow<Map<MediaItemId, PlayState>> =
        rows.map { held -> held.mapValues { it.value.state } }

    override suspend fun setPlayed(itemId: MediaItemId, played: Boolean) {
        if (played) put(itemId.value, PlayState.Played) else rows.value -= itemId
    }

    override suspend fun restore(itemId: MediaItemId, state: PlayState, savedAtEpochMs: Long): Boolean {
        val held = rows.value[itemId]?.savedAtEpochMs
        if (held != null && held > savedAtEpochMs) return false
        rows.value += itemId to StoredPlace(state, savedAtEpochMs)
        return true
    }
}

private const val SHORT_REPLAY_MS = 5_000L

class PlacesFromDevicesTest {

    private val minute = 60_000L
    private val hour = 60 * minute
    private val year = 365 * 24 * hour
    private val bar = "🔈 Bar"

    private var realNow = 1_700_000_000_000L
    private var phoneIsWrongBy = 0L
    private var piIsWrongBy = 0L

    private inner class FakePi(var epoch: String = "e1") {
        val rows = linkedMapOf<String, DevicePlace>()
        var latest = 0L
        private val wentOnAtMs = realNow + piIsWrongBy - hour

        fun at(id: String, ms: Long, finished: Boolean = false, label: String = bar) {
            rows[id] = DevicePlace(
                ++latest,
                id,
                label,
                ms,
                hour,
                finished,
                atMs = realNow + piIsWrongBy,
                wentOnFromMs = 0,
                wentOnAtMs = wentOnAtMs,
            )
        }

        fun sentAgain(id: String) {
            rows[id]?.let { rows[id] = it.copy(beforeItWasSentAgain = true) }
        }

        fun answer(after: Long) =
            DevicePlacesAnswer(epoch, latest, realNow + piIsWrongBy, rows.values.filter { it.seq > after })
    }

    private inner class Phone(val pi: FakePi, book: PlaceBook = PlaceBook()) {
        val store = RowsInMemory { realNow + phoneIsWrongBy }
        var loaded: String? = null
        var saved = book
        var places = open()

        fun open() = PlacesFromDevices(
            store,
            { loaded },
            load = { PlacesFromDevices.decode(PlacesFromDevices.encode(saved)) },
            keep = { saved = it },
            clock = { realNow + phoneIsWrongBy },
        )

        suspend fun collect() = places.arrived(pi.answer(places.ask("me").after))

        suspend fun sends(id: String, begun: Begun = Begun.TOLD) {
            val stood = places.asTheyStand(listOf(id)) { begun }
            pi.sentAgain(id)
            places.sent(stood)
        }

        fun plays(id: String, toMs: Long) = store.put(id, PlayState.InProgress(toMs, hour))

        suspend fun at(id: String): Long? = store.resumePositionMs(MediaItemId(id))

        suspend fun state(id: String) = store.playState(MediaItemId(id))

        fun other(id: String) = places.others.value[id]?.let { it.device to it.positionMs }
    }

    private val pi = FakePi()

    private fun later(ms: Long = minute) {
        realNow += ms
    }

    private suspend fun phone(on: FakePi = pi) = Phone(on).apply { collect() }

    @Before
    fun quiet() = Vitals.clear()

    @After
    fun tidy() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
        Vitals.clear()
    }

    private suspend fun Phone.listensThenSends(id: String = "a", ms: Long = 12 * minute) {
        plays(id, ms)
        later()
        sends(id)
        later()
    }

    @Test
    fun `the phone goes on where the speaker stopped, and its own old place is still there`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        pi.at("a", 40 * minute)

        phone.collect()

        assertEquals(40 * minute, phone.at("a"))
        assertEquals(null to 12 * minute, phone.other("a"))
    }

    @Test
    fun `the speaker going on moves it again, and the phone's own place stays the other one`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        listOf(20L, 30L, 40L).forEach {
            pi.at("a", it * minute)
            later()
            phone.collect()
        }

        assertEquals(40 * minute, phone.at("a"))
        assertEquals(null to 12 * minute, phone.other("a"))
    }

    @Test
    fun `with the clock of the phone or the Pi a year wrong the same thing happens`() = runTest {
        listOf(year to 0L, -year to 0L, 0L to year, 0L to -year).forEach { (phoneOff, piOff) ->
            phoneIsWrongBy = phoneOff
            piIsWrongBy = piOff
            val here = FakePi()
            val phone = phone(here)
            phone.listensThenSends()
            here.at("a", 40 * minute)
            phone.collect()
            assertEquals("only the device moved", 40 * minute, phone.at("a"))

            later()
            phone.plays("a", 45 * minute)
            later()
            here.at("a", 41 * minute)
            later()
            phone.collect()
            assertEquals("the device last, further back", 41 * minute, phone.at("a"))
            assertEquals(null to 45 * minute, phone.other("a"))

            here.at("a", 42 * minute)
            later()
            phone.plays("a", 50 * minute)
            phone.collect()
            assertEquals("the phone last", 50 * minute, phone.at("a"))
            assertEquals(bar to 42 * minute, phone.other("a"))
        }
    }

    @Test
    fun `a clock that jumps in between never loses a place, whichever one stays`() = runTest {
        val jumps = listOf<() -> Unit>(
            { phoneIsWrongBy = year },
            { phoneIsWrongBy = -year },
            { piIsWrongBy = year },
            { piIsWrongBy = -year },
        )
        jumps.forEach { jump ->
            phoneIsWrongBy = 0
            piIsWrongBy = 0
            val here = FakePi()
            val phone = phone(here)
            phone.listensThenSends()
            here.at("a", 40 * minute)
            later()
            phone.plays("a", 20 * minute)
            jump()
            later()

            phone.collect()

            val there = setOf(phone.at("a"), phone.other("a")?.second)
            assertEquals(setOf(20 * minute, 40 * minute), there)
        }
    }

    @Test
    fun `while the item is in the phone's player its place waits, and is judged when it is let go`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        phone.loaded = "a"
        pi.at("a", 40 * minute)
        phone.collect()
        assertEquals(12 * minute, phone.at("a"))
        assertEquals(bar to 40 * minute, phone.other("a"))

        phone.collect()
        assertEquals("still loaded, now paused", 12 * minute, phone.at("a"))

        phone.loaded = "b"
        phone.collect()
        assertEquals(40 * minute, phone.at("a"))
        assertEquals(null to 12 * minute, phone.other("a"))
    }

    @Test
    fun `an item the phone played on with while the place waited stays the phone's`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        phone.loaded = "a"
        pi.at("a", 40 * minute)
        phone.collect()
        later()
        phone.plays("a", 15 * minute)

        phone.loaded = null
        phone.collect()

        assertEquals(15 * minute, phone.at("a"))
        assertEquals(bar to 40 * minute, phone.other("a"))
    }

    @Test
    fun `an older place that still waits when the item is sent again does not win over the phone's newer one`() =
        runTest {
            val phone = phone()
            phone.listensThenSends()
            phone.loaded = "a"
            pi.at("a", 5 * minute)
            phone.collect()
            later()
            phone.plays("a", 30 * minute)
            later()
            phone.sends("a")

            phone.loaded = null
            phone.collect()

            assertEquals(30 * minute, phone.at("a"))
            assertEquals(bar to 5 * minute, phone.other("a"))
        }

    @Test
    fun `sent again without having moved, the speaker's place wins though the old place was saved again since`() =
        runTest {
            val phone = phone()
            phone.listensThenSends()
            phone.loaded = "a"
            pi.at("a", 40 * minute)
            phone.collect()
            later()
            phone.sends("a")
            later()
            phone.plays("a", 12 * minute)

            phone.loaded = "b"
            phone.collect()

            assertEquals(40 * minute, phone.at("a"))
            assertEquals(null to 12 * minute, phone.other("a"))
        }

    @Test
    fun `that the phone moved between two sends is remembered through a third`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        phone.loaded = "a"
        pi.at("a", 5 * minute)
        phone.collect()
        later()
        phone.plays("a", 30 * minute)
        later()
        repeat(2) { phone.sends("a") }

        phone.loaded = null
        phone.collect()

        assertEquals(30 * minute, phone.at("a"))
        assertEquals(bar to 5 * minute, phone.other("a"))
    }

    @Test
    fun `a device that starts the item over leaves the further place waiting`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        phone.loaded = "a"
        pi.at("a", 40 * minute)
        phone.collect()
        phone.sends("a", Begun.CHOSEN)
        listOf(minute / 2, 12 * minute, 20 * minute).forEach {
            later()
            pi.at("a", it, label = "📺 TV")
            phone.collect()
            assertEquals("after $it", bar to 40 * minute, phone.other("a"))
        }

        phone.loaded = "b"
        phone.collect()

        assertEquals(40 * minute, phone.at("a"))
        assertEquals(null to 12 * minute, phone.other("a"))
    }

    @Test
    fun `row 6, wound back on the same device since the send, the newer place waits in its stead`() = runTest {
        val phone = phone()
        phone.plays("a", 12 * minute)
        phone.sends("a", Begun.CHOSEN)
        phone.loaded = "a"
        listOf(40 * minute, 25 * minute).forEach {
            later()
            pi.at("a", it)
            phone.collect()
            assertEquals(bar to it, phone.other("a"))
        }

        phone.loaded = null
        phone.collect()

        assertEquals(25 * minute, phone.at("a"))
        assertEquals(null to 12 * minute, phone.other("a"))
    }

    @Test
    fun `row 3, wound back behind the phone's place, the newer one of the same send is the other place`() = runTest {
        val phone = phone()
        phone.plays("b", 30 * minute)
        phone.sends("b", Begun.LATER)
        listOf(20 * minute, 10 * minute).forEach {
            later()
            pi.at("b", it)
            phone.collect()
            assertEquals(bar to it, phone.other("b"))
        }

        assertEquals(30 * minute, phone.at("b"))
    }

    @Test
    fun `a device at the phone's place moves nothing, and an older place further on is still there`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        phone.loaded = "a"
        pi.at("a", 40 * minute)
        phone.collect()
        later()
        phone.plays("a", 13 * minute)
        phone.sends("a")
        later()
        pi.at("a", 13 * minute + 2_000, label = "📺 TV")
        phone.collect()

        phone.loaded = null
        phone.collect()

        assertEquals(13 * minute, phone.at("a"))
        assertEquals(bar to 40 * minute, phone.other("a"))
    }

    @Test
    fun `an item heard to its end keeps its mark when it only comes along in a queue`() = runTest {
        val phone = phone()
        phone.store.setPlayed(MediaItemId("b"), true)
        phone.sends("b", Begun.LATER)
        later()
        pi.at("b", minute / 2)

        phone.collect()

        assertEquals(PlayState.Played, phone.state("b"))
        assertEquals(bar to minute / 2, phone.other("b"))
    }

    @Test
    fun `an item heard to its end and chosen again is replayed as on the phone, a short replay leaves the mark`() =
        runTest {
            val phone = phone()
            phone.store.setPlayed(MediaItemId("b"), true)
            phone.sends("b", Begun.CHOSEN)
            later()
            pi.at("b", 3_000)
            phone.collect()
            assertEquals(PlayState.Played, phone.state("b"))

            later()
            pi.at("b", 10 * minute)
            phone.collect()

            assertEquals(PlayState.InProgress(10 * minute, hour), phone.state("b"))
        }

    @Test
    fun `without a note of the send, an older place ahead of the phone's moves nothing`() = runTest {
        val phone = phone()
        pi.at("a", 40 * minute)
        later()
        phone.plays("a", 12 * minute)

        phone.collect()

        assertEquals(12 * minute, phone.at("a"))
        assertEquals(bar to 40 * minute, phone.other("a"))
    }

    @Test
    fun `an item the device began at its start keeps the phone's place until the device is past it`() = runTest {
        val phone = phone()
        phone.plays("b", 30 * minute)
        phone.sends("b", Begun.LATER)
        later()
        pi.at("b", minute)
        phone.collect()
        assertEquals(30 * minute, phone.at("b"))
        assertEquals(bar to minute, phone.other("b"))

        later()
        pi.at("b", 31 * minute)
        phone.collect()

        assertEquals(31 * minute, phone.at("b"))
        assertEquals(null to 30 * minute, phone.other("b"))
    }

    @Test
    fun `marked as not played, an older place moves nothing and a newer one does`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        pi.at("a", 40 * minute)
        later()
        phone.store.setPlayed(MediaItemId("a"), false)
        phone.places.reset("a")

        phone.collect()
        assertNull(phone.at("a"))

        later()
        pi.at("a", 41 * minute)
        phone.collect()
        assertEquals(41 * minute, phone.at("a"))
    }

    @Test
    fun `heard to its end is played, and a TV cut off at 40 of 60 minutes is not`() = runTest {
        val phone = phone()
        phone.listensThenSends("done")
        phone.listensThenSends("cut")
        pi.at("done", 59 * minute, finished = true)
        pi.at("cut", 40 * minute, label = "📺 TV")

        phone.collect()

        assertEquals(PlayState.Played, phone.state("done"))
        assertEquals(PlayState.InProgress(40 * minute, hour), phone.state("cut"))
    }

    @Test
    fun `what the Pi held before this phone first asked is only the other place`() = runTest {
        pi.at("a", 40 * minute)
        val phone = Phone(pi).apply { plays("a", 12 * minute) }

        phone.collect()

        assertEquals(12 * minute, phone.at("a"))
        assertEquals(bar to 40 * minute, phone.other("a"))
    }

    @Test
    fun `a Pi that lost its file or got an old copy back moves nothing back, and takes nothing twice`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        pi.at("a", 20 * minute)
        val old = pi.rows.toMap() to pi.latest
        pi.at("a", 40 * minute)
        phone.collect()

        pi.rows.clear()
        pi.rows.putAll(old.first)
        pi.latest = old.second
        repeat(3) { phone.collect() }
        assertEquals("an old copy", 40 * minute, phone.at("a"))

        val empty = FakePi("e2")
        val same = Phone(empty, phone.saved).apply { plays("a", 40 * minute) }
        repeat(3) { same.collect() }
        assertEquals("a lost file", 40 * minute, same.at("a"))
        later()
        empty.at("a", 41 * minute)
        same.collect()
        assertEquals("and new places still come", 41 * minute, same.at("a"))
    }

    @Test
    fun `the app starting again knows what it knew`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        phone.places = phone.open()
        pi.at("a", 40 * minute)

        phone.collect()

        assertEquals(40 * minute, phone.at("a"))
        assertEquals(phone.places.others.value, phone.open().others.value)
    }

    @Test
    fun `going to the other place leaves the place one was at`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        pi.at("a", 40 * minute)
        phone.collect()

        phone.places.leftFor("a", 40 * minute + 2_000, hour)
        assertEquals("still where the speaker was", bar to 40 * minute + 2_000, phone.other("a"))

        phone.places.leftFor("a", 50 * minute, hour)
        assertEquals("reached here", null to 50 * minute, phone.other("a"))
    }

    @Test
    fun `a failing store keeps the place for the next time`() = runTest {
        val phone = phone()
        phone.listensThenSends()
        pi.at("a", 40 * minute)
        phone.store.broken = true
        phone.collect()
        assertEquals("1", Vitals.snapshot()["devicePlaces.failed"])

        phone.store.broken = false
        phone.collect()

        assertEquals(40 * minute, phone.at("a"))
    }

    @Test
    fun `the log and the state say what was decided, why, and when places last came`() = runTest {
        val said = mutableListOf<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> said += message }
        val phone = phone()
        assertEquals("none yet", Vitals.snapshot()["devicePlaces.came"])
        phone.listensThenSends()
        pi.at("a", 40 * minute)
        phone.collect()
        DevicePlacesProgressStore(phone.store) { phone.places }.resumePositionMs(MediaItemId("a"))

        assertEquals("last at $realNow", Vitals.snapshot()["devicePlaces.came"])
        assertEquals("1", Vitals.snapshot()["devicePlaces.taken"])
        assertEquals(said.toString(), 1, said.count { "device-place: a taken: only the device moved" in it })
        assertTrue(said.toString(), said.any { it.endsWith("${40 * minute}ms, from $bar") })

        phone.places.arrived(null)
        assertEquals("this Pi sends none", Vitals.snapshot()["devicePlaces.came"])
    }

    @Test
    fun `each home has a book of its own, and its address is not in the name`() {
        val homes = listOf("https://home.example.org", "https://other.example.org")

        val names = homes.map { PlacesFromDevices.keyOf(it) }

        assertEquals(2, names.toSet().size)
        assertTrue("$names", names.none { "example" in it })
    }

    @Test
    fun `the book keeps the newest and no more`() {
        var book = PlaceBook()
        repeat(700) {
            book = book.sent(mapOf("i$it" to NotedPlace(1_000))).reset("i$it", 1)
                .withOther("i$it", OtherPlace(1_000))
        }

        assertEquals(500, book.sentWith.size)
        assertEquals(200, book.resets.size)
        assertEquals(200, book.others.size)
        assertTrue("i699" in book.sentWith && "i699" in book.others && "i699" in book.resets)
    }
}
