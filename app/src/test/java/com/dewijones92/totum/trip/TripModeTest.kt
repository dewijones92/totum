package com.dewijones92.totum.trip

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.settings.DownloadChoice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

@OptIn(ExperimentalCoroutinesApi::class)
class TripModeTest {

    private val group = QueueGroup("feed:show", "A show")
    private val scopes = mutableListOf<CoroutineScope>()

    @After
    fun stopWatchers() = scopes.forEach { it.cancel() }

    private fun tripTest(body: suspend TestScope.() -> Unit) = runTest {
        try {
            body()
        } finally {
            scopes.forEach { it.cancel() }
        }
    }

    private fun entry(id: String) = QueueEntry(
        PlayableItem(
            MediaItem(
                MediaItemId(id),
                SourceId("feed"),
                id,
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://example.com/$id.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
        group,
    )

    private class Rig(
        scope: CoroutineScope,
        queue: List<QueueEntry>,
        val now: MutableStateFlow<Long>,
        val store: InMemoryTripStore = InMemoryTripStore(),
    ) {
        val queueState = MutableStateFlow(QueueSnapshot(queue))
        val queueLoaded = MutableStateFlow(true)
        val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 8)
        val cancelled = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
        val moving = MutableStateFlow(false)
        var unmetered = true
        var batchRunning = false
        var states: Map<MediaItemId, DownloadState> = emptyMap()
        var statesWait: CompletableDeferred<Unit>? = null
        var whenLooking: () -> Unit = {}
        var piFiles: List<PiFile> = emptyList()
        var home: Set<String> = emptySet()
        var cancelledByYou: Set<String> = emptySet()
        val fetched = mutableListOf<List<String>>()
        val copied = mutableListOf<String>()
        val announced = mutableListOf<TripVerdict>()

        val trip = TripMode(
            store = store,
            ports = TripPorts(
                queue = queueState,
                queueLoaded = queueLoaded,
                changes = changes,
                states = {
                    whenLooking()
                    statesWait?.await()
                    states
                },
                unmetered = { unmetered },
                finished = { false },
                fetchesAudioOnly = { true },
                atHome = { it.item.id.value in home },
                cancelled = { cancelledByYou.mapTo(mutableSetOf()) { MediaItemId(it) } },
                choice = { DownloadChoice.Sound },
                piFiles = { piFiles },
                copyFromPi = { copied += it.value },
                freeBytes = { null },
                fetch = { _, items, _ -> fetched += items.map { it.item.id.value } },
                batchRunning = { batchRunning },
                batchCancelled = cancelled,
                moving = moving,
                batchTitle = "the trip",
                announce = { announced += it },
            ),
            scope = scope,
            clock = { now.value },
        )
    }

    private fun TestScope.rig(vararg ids: String, store: InMemoryTripStore = InMemoryTripStore()): Rig {
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + SupervisorJob()).also { scopes += it }
        return Rig(scope, ids.map(::entry), MutableStateFlow(START), store)
    }

    @Test
    fun `arming asks for the next few of each group and shows progress`() = tripTest {
        val rig = rig("a", "b", "c", "d")

        rig.trip.arm(START + HOUR * 2, perGroup = 3, why = "test")
        runCurrent()

        assertEquals(listOf(listOf("a", "b", "c")), rig.fetched)
        val status = rig.trip.status.value as TripStatus.On
        assertEquals(START + HOUR * 2, status.departureAtMs)
        assertEquals(3, status.progress?.wanted)
        assertEquals(3, status.progress?.fetching)
        assertFalse(status.waitingForWifi)
        assertTrue(rig.store.read().armed)
    }

    @Test
    fun `on mobile data it waits and fetches nothing`() = tripTest {
        val rig = rig("a", "b")
        rig.unmetered = false

        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()

        assertTrue(rig.fetched.isEmpty())
        assertTrue((rig.trip.status.value as TripStatus.On).waitingForWifi)
    }

    @Test
    fun `a change in the queue is looked at again and only what is new is asked for`() = tripTest {
        val rig = rig("a", "b")
        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()
        rig.states = mapOf(MediaItemId("a") to DownloadState.Downloaded("/x/a.mp3"))

        rig.changes.tryEmit(Unit)
        runCurrent()

        assertEquals(listOf(listOf("a", "b"), listOf("b")), rig.fetched)
        assertEquals(1, (rig.trip.status.value as TripStatus.On).progress?.onPhone)
    }

    @Test
    fun `a running batch is not given a second one`() = tripTest {
        val rig = rig("a", "b")
        rig.batchRunning = true

        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()

        assertTrue(rig.fetched.isEmpty())
    }

    @Test
    fun `a queued item the Pi has, and other files the Pi has ready, come through the Pi copy path`() = tripTest {
        val rig = rig("a", "b")
        rig.home = setOf("a")
        rig.piFiles = listOf(PiFile(MediaItemId("a"), "a", 10), PiFile(MediaItemId("z"), "z", 10))

        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()

        assertEquals(listOf(listOf("b")), rig.fetched)
        assertEquals(listOf("a", "z"), rig.copied)
        assertEquals(2, (rig.trip.status.value as TripStatus.On).progress?.fromPi)
    }

    @Test
    fun `a download you cancelled is not copied or fetched by the trip, at home or on the phone`() = tripTest {
        val rig = rig("a", "b", "c")
        rig.home = setOf("a")
        rig.cancelledByYou = setOf("a", "b", "z")
        rig.piFiles = listOf(PiFile(MediaItemId("a"), "a", 10), PiFile(MediaItemId("z"), "z", 10))

        rig.trip.arm(START + HOUR, perGroup = 3, why = "test")
        runCurrent()

        assertEquals(listOf(listOf("c")), rig.fetched)
        assertTrue("copied ${rig.copied}", rig.copied.isEmpty())
    }

    @Test
    fun `a Pi copy that keeps failing is asked for twice and then left alone`() = tripTest {
        val rig = rig("a", "b")
        rig.home = setOf("a")
        rig.states = mapOf(MediaItemId("a") to DownloadState.Failed("the copy broke"))

        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()
        repeat(4) {
            rig.changes.tryEmit(Unit)
            runCurrent()
        }

        assertEquals(listOf("a", "a"), rig.copied)
        assertEquals(1, (rig.trip.status.value as TripStatus.On).progress?.failed)
    }

    @Test
    fun `the goes already used are remembered across a restart`() = tripTest {
        val store = InMemoryTripStore()
        val first = rig("a", store = store)
        first.home = setOf("a")
        first.states = mapOf(MediaItemId("a") to DownloadState.Failed("the copy broke"))
        first.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()
        first.changes.tryEmit(Unit)
        runCurrent()
        assertEquals(listOf("a", "a"), first.copied)

        val relaunched = rig("a", store = store)
        relaunched.home = setOf("a")
        relaunched.states = first.states
        relaunched.trip.start()
        runCurrent()

        assertTrue("a relaunch does not start the copies again", relaunched.copied.isEmpty())
    }

    @Test
    fun `the departure time ends trip mode`() = tripTest {
        val rig = rig("a")
        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()

        rig.now.value = START + HOUR
        val answer = rig.trip.passNow("test")

        assertEquals("departure time came", answer)
        assertEquals(TripStatus.Off, rig.trip.status.value)
        assertFalse(rig.store.read().armed)
    }

    @Test
    fun `the 15-minute job's look is on the trip's own thread, where arming clears what a look reads`() = runTest {
        val own = Executors.newSingleThreadExecutor { Thread(it, "trip-thread") }.asCoroutineDispatcher()
        val lookedOn = CopyOnWriteArrayList<String>()
        own.use {
            val scope = CoroutineScope(own + SupervisorJob()).also { scopes += it }
            val armed = InMemoryTripStore(TripSettings(START + HOUR, 2))
            val rig = Rig(scope, listOf(entry("a")), MutableStateFlow(START), armed)
            rig.whenLooking = { lookedOn += Thread.currentThread().name.substringBefore(" @") }

            val answer = rig.trip.passNow("test")

            assertEquals("0 of 1 on the phone", answer)
        }
        assertEquals(listOf("trip-thread"), lookedOn)
    }

    @Test
    fun `at departure it says what is on the phone and what is not`() = tripTest {
        val rig = rig("a", "b", "c")
        rig.states = mapOf(MediaItemId("a") to DownloadState.Downloaded("/f/a.mp3"))
        rig.trip.arm(START + HOUR, perGroup = 3, why = "test")
        runCurrent()
        assertTrue("nothing is said while the trip is running", rig.announced.isEmpty())

        rig.now.value = START + HOUR
        rig.trip.passNow("test")

        val verdict = rig.announced.single()
        assertEquals(3, verdict.wanted)
        assertEquals(1, verdict.ready)
        assertEquals(2, verdict.stillToCome)
        assertFalse(verdict.allReady)
    }

    @Test
    fun `a change in the queue at the moment of departure does not lose the notice`() = tripTest {
        val rig = rig("a", "b")
        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()
        rig.now.value = START + HOUR
        rig.statesWait = CompletableDeferred()
        rig.changes.tryEmit(Unit)
        runCurrent()
        assertTrue("still working it out", rig.announced.isEmpty())

        rig.statesWait = null
        rig.changes.tryEmit(Unit)
        runCurrent()

        assertEquals(2, rig.announced.single().wanted)
        assertEquals(TripStatus.Off, rig.trip.status.value)
    }

    @Test
    fun `stopping the trip while its notice is worked out says nothing`() = tripTest {
        val rig = rig("a")
        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()
        rig.now.value = START + HOUR
        val waiting = CompletableDeferred<Unit>()
        rig.statesWait = waiting
        rig.changes.tryEmit(Unit)
        runCurrent()

        rig.trip.disarm("by hand")
        waiting.complete(Unit)
        runCurrent()

        assertTrue(rig.announced.isEmpty())
        assertEquals(TripStatus.Off, rig.trip.status.value)
    }

    @Test
    fun `at departure with everything on the phone it says ready`() = tripTest {
        val rig = rig("a", "b")
        rig.states = listOf("a", "b").associate { MediaItemId(it) to DownloadState.Downloaded("/f/$it.mp3") }
        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()

        rig.now.value = START + HOUR
        rig.trip.passNow("test")

        assertTrue(rig.announced.single().allReady)
    }

    @Test
    fun `stopping it by hand or from the strip says nothing, and an empty queue has nothing to say`() = tripTest {
        val stopped = rig("a")
        stopped.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()
        stopped.trip.disarm("by hand")
        val cancelled = rig("a")
        cancelled.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()
        cancelled.cancelled.tryEmit(Unit)
        runCurrent()
        val empty = rig()
        empty.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()
        empty.now.value = START + HOUR
        empty.trip.passNow("test")

        assertTrue(stopped.announced.isEmpty())
        assertTrue(cancelled.announced.isEmpty())
        assertTrue(empty.announced.isEmpty())
    }

    @Test
    fun `cancelling the batch from the strip switches trip mode off`() = tripTest {
        val rig = rig("a")
        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()

        rig.cancelled.tryEmit(Unit)
        runCurrent()

        assertEquals(TripStatus.Off, rig.trip.status.value)
        assertFalse(rig.store.read().armed)
    }

    @Test
    fun `stopping it by hand clears it, and a second stop does nothing`() = tripTest {
        val rig = rig("a")
        rig.trip.arm(START + HOUR, perGroup = 2, why = "test")
        runCurrent()

        rig.trip.disarm("test")
        rig.trip.disarm("again")

        assertEquals(TripStatus.Off, rig.trip.status.value)
    }

    @Test
    fun `a time in the past is refused and the count is kept in range`() = tripTest {
        val rig = rig("a")

        rig.trip.arm(START - 1, perGroup = 3, why = "test")
        assertEquals(TripStatus.Off, rig.trip.status.value)

        rig.trip.arm(START + HOUR, perGroup = 500, why = "test")
        assertEquals(TripSettings.MAX_PER_GROUP, rig.trip.settings.value.perGroup)
    }

    @Test
    fun `a trip still ahead resumes at launch and one that has passed is dropped`() = tripTest {
        val resumed = rig("a")
        resumed.store.write(TripSettings(START + HOUR, 4))
        val fresh = TripMode(
            resumed.store,
            resumedPorts(resumed),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)).also { scopes += it },
            { START }
        )
        fresh.start()
        runCurrent()
        assertTrue(fresh.status.value is TripStatus.On)

        val stale = rig("a")
        stale.store.write(TripSettings(START - HOUR, 4))
        val gone = TripMode(
            stale.store,
            resumedPorts(stale),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler)).also { scopes += it },
            { START }
        )
        gone.start()
        assertEquals(TripStatus.Off, gone.status.value)
        assertFalse(stale.store.read().armed)
    }

    @Test
    fun `a departure that passed while the app was closed is announced once as a late verdict`() = tripTest {
        val stale = InMemoryTripStore().also { it.write(TripSettings(START - HOUR, 4)) }
        val rig = rig("a", "b", store = stale)

        rig.trip.start()
        runCurrent()

        assertEquals("the verdict is announced", 1, rig.announced.size)
        assertEquals(2, rig.announced.single().wanted)
        assertEquals(0, rig.announced.single().ready)
        assertEquals(TripStatus.Off, rig.trip.status.value)
        assertFalse(stale.read().armed)

        rig.trip.start()
        runCurrent()
        assertEquals("and only once", 1, rig.announced.size)
    }

    @Test
    fun `the late verdict waits for the saved queue to load`() = tripTest {
        val stale = InMemoryTripStore().also { it.write(TripSettings(START - HOUR, 4)) }
        val rig = rig("a", "b", store = stale)
        val saved = rig.queueState.value
        rig.queueState.value = QueueSnapshot(emptyList())
        rig.queueLoaded.value = false

        rig.trip.start()
        runCurrent()
        assertTrue("nothing to say about a queue that is not there yet", rig.announced.isEmpty())

        rig.queueState.value = saved
        rig.queueLoaded.value = true
        runCurrent()

        assertEquals(2, rig.announced.single().wanted)
    }

    @Test
    fun `a pass before the saved queue has loaded waits for it instead of finding nothing to fetch`() = tripTest {
        val armed = InMemoryTripStore().also { it.write(TripSettings(START + HOUR, 4)) }
        val rig = rig("a", "b", store = armed)
        val saved = rig.queueState.value
        rig.queueState.value = QueueSnapshot(emptyList())
        rig.queueLoaded.value = false

        val said = async { rig.trip.passNow("the 15-minute job") }
        advanceTimeBy(1_000)
        assertTrue(rig.fetched.isEmpty())
        rig.queueState.value = saved
        rig.queueLoaded.value = true

        assertEquals("0 of 2 on the phone", said.await())
        assertEquals(listOf(listOf("a", "b")), rig.fetched)
    }

    @Test
    fun `the job stays until what it asked for has stopped coming in`() = tripTest {
        val armed = InMemoryTripStore().also { it.write(TripSettings(START + HOUR, 4)) }
        val rig = rig("a", store = armed)

        val job = launch { rig.trip.passNow("the 15-minute job") }
        advanceTimeBy(5_000)
        rig.moving.value = true
        advanceTimeBy(60_000)
        assertTrue("a download is coming in", job.isActive)

        rig.moving.value = false
        advanceTimeBy(5_000)
        assertTrue("a short pause between two of them is not the end", job.isActive)
        advanceTimeBy(20_000)
        runCurrent()

        assertFalse(job.isActive)
    }

    @Test
    fun `the job leaves before Android would stop it, however long a download takes`() = tripTest {
        val armed = InMemoryTripStore().also { it.write(TripSettings(START + HOUR, 4)) }
        val rig = rig("a", store = armed)
        rig.moving.value = true

        val job = launch { rig.trip.passNow("the 15-minute job") }
        advanceTimeBy(9 * 60_000L + 1)
        runCurrent()

        assertFalse(job.isActive)
    }

    @Test
    fun `a saved queue that never loads gives no verdict, even if it loads much later`() = tripTest {
        val stale = InMemoryTripStore().also { it.write(TripSettings(START - HOUR, 4)) }
        val rig = rig("a", store = stale)
        rig.queueLoaded.value = false

        rig.trip.start()
        advanceTimeBy(30_001)
        rig.queueLoaded.value = true
        runCurrent()

        assertTrue(rig.announced.isEmpty())
        assertFalse(stale.read().armed)
    }

    @Test
    fun `a departure that passed while the app was closed with nothing wanted announces nothing`() = tripTest {
        val stale = InMemoryTripStore().also { it.write(TripSettings(START - HOUR, 4)) }
        val rig = rig(store = stale)

        rig.trip.start()
        runCurrent()

        assertTrue(rig.announced.isEmpty())
        assertFalse(stale.read().armed)
    }

    private fun resumedPorts(rig: Rig) = TripPorts(
        queue = rig.queueState,
        queueLoaded = rig.queueLoaded,
        changes = rig.changes,
        states = { emptyMap() },
        unmetered = { true },
        finished = { false },
        fetchesAudioOnly = { true },
        atHome = { false },
        choice = { DownloadChoice.Sound },
        piFiles = { emptyList() },
        copyFromPi = {},
        freeBytes = { null },
        fetch = { _, _, _ -> },
        batchRunning = { false },
        batchCancelled = rig.cancelled,
        moving = rig.moving,
        batchTitle = "the trip",
    )

    @Test
    fun `the settings survive a round trip through their codec`() {
        val settings = TripSettings(1_234L, 7)

        assertEquals(settings, TripCodec.decode(TripCodec.encode(settings)))
    }

    private companion object {
        const val START = 1_000_000L
        const val HOUR = 3_600_000L
    }
}
