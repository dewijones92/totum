package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ABadConnectionPausesADownloadTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val store = InMemoryDownloadStore()

    private fun media(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("feed-1"),
        title = "Episode $id",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/$id.mp3"),
    )

    private val item = media("ep-1")

    private val firstWaitMs = RetryPolicy.NETWORK_LADDER_MS.first()

    private fun TestScope.manager(
        strategy: DownloadStrategy,
        connectivity: Connectivity = Connectivity.ALWAYS_ONLINE,
        automaticMayUse: (Signal) -> Boolean = { true },
    ) = DefaultDownloadManager(
        tempFolder.root,
        store,
        strategy,
        backgroundScope,
        connectivity = connectivity,
        automaticMayUse = automaticMayUse,
        clockMs = { testScheduler.currentTime },
    )

    private suspend fun DefaultDownloadManager.phaseOf(id: MediaItemId): DownloadPhase? =
        (observe(id).first() as? DownloadState.Downloading)?.phase

    private fun scripted(vararg answers: (File) -> List<DownloadState>): Pair<DownloadStrategy, () -> Int> {
        var calls = 0
        val strategy = DownloadStrategy { _, target, _ ->
            val answer = answers[minOf(calls, answers.size - 1)]
            calls++
            flowOf(*answer(target).toTypedArray())
        }
        return strategy to { calls }
    }

    private val timesOut: (File) -> List<DownloadState> =
        { listOf(DownloadState.Downloading(1_700, 4_000), DownloadState.Failed("Read timed out. (read timeout=45)")) }

    private val lands: (File) -> List<DownloadState> = { listOf(DownloadState.Downloaded(it.absolutePath)) }

    @Test
    fun `a timeout pauses the download instead of failing it, and it lands by itself`() = runTest {
        val (strategy, calls) = scripted(timesOut, lands)
        val events = mutableListOf<DownloadState>()
        val manager = manager(strategy)
        backgroundScope.launch { manager.events().collect { events += it.state } }
        runCurrent()

        manager.download(item)
        runCurrent()

        assertEquals(1, calls())
        val held = store.get(item.id)
        assertTrue("the row must stay Downloading while paused, but was $held", held is DownloadState.Downloading)
        assertTrue(manager.phaseOf(item.id) is DownloadPhase.RetryingIn)
        assertTrue("no Failed may reach the notifications: $events", events.none { it is DownloadState.Failed })

        advanceTimeBy(firstWaitMs + 1_000)
        runCurrent()

        assertEquals(2, calls())
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
        assertTrue("no Failed may reach the notifications: $events", events.none { it is DownloadState.Failed })
    }

    @Test
    fun `a download YouTube tells to wait for hours is not given up, and says why it waits`() = runTest {
        val hour = 60 * 60_000L
        var calls = 0
        val strategy = DownloadStrategy { _, target, _ ->
            calls++
            val untilMs = testScheduler.currentTime + hour
            val told = DownloadState.Failed("backing off after a bot check", askAgainAtMs = untilMs)
            flowOf(if (calls <= 5) told else lands(target).single())
        }
        val manager = manager(strategy)
        manager.download(item)

        repeat(5) { round ->
            advanceTimeBy(hour - 60_000)
            runCurrent()
            assertEquals("round $round asked before the wait was over", round + 1, calls)
            val phase = manager.phaseOf(item.id) as DownloadPhase.RetryingIn
            assertTrue("$phase", phase.toldToWait)
            assertTrue("$phase", phase.atMs >= (round + 1) * hour)
            advanceTimeBy(60_000 + 2_000)
            runCurrent()
        }

        assertEquals(6, calls)
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `after an attempt that got somewhere the next try is soon again`() = runTest {
        val getsSomewhere: (File) -> List<DownloadState> = {
            listOf(
                DownloadState.Downloading(1_700, 50_000_000),
                DownloadState.Downloading(1_700 + A_STEP_FORWARD_BYTES, 50_000_000),
                DownloadState.Failed("Read timed out. (read timeout=45)"),
            )
        }
        val (strategy, calls) = scripted(timesOut, timesOut, timesOut, getsSomewhere, lands)

        manager(strategy).download(item)
        advanceTimeBy(RetryPolicy.NETWORK_LADDER_MS.take(3).sum() + 1_000)
        runCurrent()
        assertEquals("three tries that brought nothing, and the one that did", 4, calls())

        advanceTimeBy(firstWaitMs + 1_000)
        runCurrent()

        assertEquals(5, calls())
        assertTrue("${store.get(item.id)}", store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `a server that sends everything again each time is asked less and less often`() = runTest {
        val fromTheStart: (File) -> List<DownloadState> = {
            listOf(
                DownloadState.Downloading(1_000, 50_000_000),
                DownloadState.Downloading(1_000 + A_STEP_FORWARD_BYTES, 50_000_000),
                DownloadState.Failed("unexpected end of stream"),
            )
        }
        val (strategy, calls) = scripted(fromTheStart, fromTheStart, lands)

        manager(strategy).download(item)
        advanceTimeBy(2 * firstWaitMs + 2_000)
        runCurrent()
        assertEquals("the second wait is longer", 2, calls())

        advanceTimeBy(RetryPolicy.NETWORK_LADDER_MS[1])
        runCurrent()

        assertEquals(3, calls())
        assertTrue("${store.get(item.id)}", store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `with no signal the row waits for signal and goes on when it returns`() = runTest {
        val connectivity = ControllableConnectivity()
        var calls = 0
        val strategy = DownloadStrategy { _, target, _ ->
            calls++
            if (calls == 1) {
                connectivity.goOffline()
                flowOf(DownloadState.Downloading(1_700, 4_000), DownloadState.Failed("Unable to resolve host"))
            } else {
                flowOf(DownloadState.Downloaded(target.absolutePath))
            }
        }
        val manager = manager(strategy, connectivity)

        manager.download(item)
        runCurrent()

        val phase = manager.phaseOf(item.id)
        assertTrue("expected WaitingForSignal but was $phase", phase is DownloadPhase.WaitingForSignal)
        assertEquals(1_700L, (phase as DownloadPhase.WaitingForSignal).bytesKept)
        advanceTimeBy(10 * 60_000)
        runCurrent()
        assertEquals("nothing may be attempted while there is no signal", 1, calls)

        connectivity.comeBack()
        advanceTimeBy(RESUME_MS)
        runCurrent()

        assertEquals(2, calls)
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `attempts made with no signal do not use up the allowance`() = runTest {
        val connectivity = ControllableConnectivity()
        var calls = 0
        val strategy = DownloadStrategy { _, target, _ ->
            calls++
            if (calls <= OFFLINE_TRIES) {
                connectivity.goOffline()
                flowOf(DownloadState.Failed("something odd happened"))
            } else {
                flowOf(DownloadState.Downloaded(target.absolutePath))
            }
        }
        val manager = manager(strategy, connectivity)

        manager.download(item)
        repeat(OFFLINE_TRIES) {
            runCurrent()
            assertTrue(manager.phaseOf(item.id) is DownloadPhase.WaitingForSignal)
            connectivity.comeBack()
            advanceTimeBy(RESUME_MS)
        }
        runCurrent()

        assertEquals(OFFLINE_TRIES + 1, calls)
        assertTrue("it must still be going to land, not Failed", store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `a failure that has nothing to do with the network gives up after its allowance with a connection`() = runTest {
        var calls = 0
        val strategy = DownloadStrategy { _, _, _ ->
            calls++
            flowOf(DownloadState.Failed("something odd happened"))
        }
        val manager = manager(strategy)

        manager.download(item)
        advanceTimeBy(RetryPolicy.OTHER_LADDER_MS.sum() + 60_000)
        runCurrent()

        assertEquals(RetryPolicy.OTHER_LADDER_MS.size + 1, calls)
        assertTrue(store.get(item.id) is DownloadState.Failed)
    }

    @Test
    fun `a network failure with a connection keeps trying past the short ladder, it never gives up`() = runTest {
        var calls = 0
        val strategy = DownloadStrategy { _, _, _ ->
            calls++
            flowOf(DownloadState.Failed("Read timed out"))
        }
        val manager = manager(strategy)

        manager.download(item)
        advanceTimeBy(RetryPolicy.NETWORK_LADDER_MS.sum() + 5 * RetryPolicy.NETWORK_LADDER_MS.last())
        runCurrent()

        assertTrue("it must still be trying, calls=$calls", calls > RetryPolicy.NETWORK_LADDER_MS.size + 3)
        assertTrue(store.get(item.id) is DownloadState.Downloading)
    }

    @Test
    fun `a failure that can never succeed still fails at once`() = runTest {
        listOf("ERROR: Video unavailable", "Join this channel to get access to members-only content").forEach { why ->
            val local = InMemoryDownloadStore()
            var calls = 0
            val strategy = DownloadStrategy { _, _, _ ->
                calls++
                flowOf(DownloadState.Failed(why))
            }
            val events = mutableListOf<DownloadState>()
            val manager = DefaultDownloadManager(
                tempFolder.newFolder(),
                local,
                strategy,
                backgroundScope,
                clockMs = { testScheduler.currentTime },
            )
            backgroundScope.launch { manager.events().collect { events += it.state } }
            runCurrent()

            manager.download(item)
            advanceTimeBy(60 * 60_000)
            runCurrent()

            assertEquals(why, 1, calls)
            assertEquals(why, why, (local.get(item.id) as DownloadState.Failed).reason)
            assertTrue(why, events.any { it is DownloadState.Failed })
        }
    }

    @Test
    fun `running out of space fails at once and says so`() = runTest {
        var calls = 0
        val strategy = DownloadStrategy { _, _, _ ->
            calls++
            flowOf(DownloadState.Failed("[Errno 28] No space left on device"))
        }
        val manager = manager(strategy)

        manager.download(item)
        advanceTimeBy(60 * 60_000)
        runCurrent()

        assertEquals(1, calls)
        assertTrue(store.get(item.id) is DownloadState.Failed)
    }

    @Test
    fun `a download the person started goes on over mobile data`() = runTest {
        val (strategy, calls) = scripted(timesOut, lands)
        val onMobileData = ControllableConnectivity(Signal(online = true, metered = true))
        val manager = manager(strategy, onMobileData) { !it.metered }

        manager.download(item)
        runCurrent()
        advanceTimeBy(firstWaitMs + 1_000)
        runCurrent()

        assertEquals("the retry must happen on mobile data", 2, calls())
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `an automatic download waits for Wi-Fi when only Wi-Fi is allowed, and says so`() = runTest {
        val (strategy, calls) = scripted(lands)
        val onMobileData = ControllableConnectivity(Signal(online = true, metered = true))
        val manager = manager(strategy, onMobileData) { !it.metered }

        withDownloadOrigin(DownloadOrigin.AUTOMATIC) { manager.download(item) }
        runCurrent()

        val phase = manager.phaseOf(item.id)
        assertTrue("expected WaitingForWifi but was $phase", phase is DownloadPhase.WaitingForWifi)
        assertEquals(0, calls())

        onMobileData.comeBack(metered = false)
        advanceTimeBy(RESUME_MS)
        runCurrent()

        assertEquals(1, calls())
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `an automatic download that times out on mobile data does not retry until Wi-Fi is back`() = runTest {
        val connectivity = ControllableConnectivity(Signal(online = true, metered = false))
        var calls = 0
        val strategy = DownloadStrategy { _, target, _ ->
            calls++
            if (calls == 1) {
                connectivity.comeBack(metered = true)
                flowOf(DownloadState.Failed("Read timed out"))
            } else {
                flowOf(DownloadState.Downloaded(target.absolutePath))
            }
        }
        val manager = manager(strategy, connectivity) { !it.metered }

        withDownloadOrigin(DownloadOrigin.AUTOMATIC) { manager.download(item) }
        runCurrent()
        advanceTimeBy(firstWaitMs + 1_000)
        runCurrent()

        assertEquals(1, calls)
        assertTrue(manager.phaseOf(item.id) is DownloadPhase.WaitingForWifi)

        connectivity.comeBack(metered = false)
        advanceTimeBy(RESUME_MS)
        runCurrent()

        assertEquals(2, calls)
    }

    @Test
    fun `a Wi-Fi only download keeps to Wi-Fi through its retries whatever the setting says`() = runTest {
        val connectivity = ControllableConnectivity(Signal(online = true, metered = false))
        var calls = 0
        val strategy = DownloadStrategy { _, target, _ ->
            calls++
            if (calls == 1) {
                connectivity.comeBack(metered = true)
                flowOf(DownloadState.Failed("Read timed out"))
            } else {
                flowOf(DownloadState.Downloaded(target.absolutePath))
            }
        }
        val manager = manager(strategy, connectivity)

        withDownloadOrigin(DownloadOrigin.WIFI_ONLY) { manager.download(item) }
        runCurrent()
        advanceTimeBy(firstWaitMs + 1_000)
        runCurrent()

        assertEquals("it must not retry over mobile data", 1, calls)
        assertTrue(manager.phaseOf(item.id) is DownloadPhase.WaitingForWifi)

        connectivity.comeBack(metered = false)
        advanceTimeBy(RESUME_MS)
        runCurrent()

        assertEquals(2, calls)
    }

    @Test
    fun `a Wi-Fi only download that can never land gives up at once on mobile data, it does not pause`() = runTest {
        listOf("ERROR: Video unavailable", "[Errno 28] No space left on device").forEach { why ->
            val local = InMemoryDownloadStore()
            val connectivity = ControllableConnectivity(Signal(online = true, metered = false))
            var calls = 0
            val strategy = DownloadStrategy { _, _, _ ->
                calls++
                connectivity.comeBack(metered = true)
                flowOf(DownloadState.Failed(why))
            }
            val manager = DefaultDownloadManager(
                tempFolder.newFolder(),
                local,
                strategy,
                backgroundScope,
                connectivity = connectivity,
                clockMs = { testScheduler.currentTime },
            )

            withDownloadOrigin(DownloadOrigin.WIFI_ONLY) { manager.download(item) }
            runCurrent()

            assertEquals(why, DownloadState.Failed(why), local.get(item.id))
            assertEquals(why, 1, calls)
        }
    }

    @Test
    fun `a hand-started download still retries over mobile data`() = runTest {
        val connectivity = ControllableConnectivity(Signal(online = true, metered = false))
        var calls = 0
        val strategy = DownloadStrategy { _, target, _ ->
            calls++
            if (calls == 1) {
                connectivity.comeBack(metered = true)
                flowOf(DownloadState.Failed("Read timed out"))
            } else {
                flowOf(DownloadState.Downloaded(target.absolutePath))
            }
        }
        val manager = manager(strategy, connectivity)

        manager.download(item)
        runCurrent()
        advanceTimeBy(firstWaitMs + RESUME_MS)
        runCurrent()

        assertEquals(2, calls)
    }

    @Test
    fun `a download leaving a pause announces that it is looking up again, so the process hold is retaken`() = runTest {
        val connectivity = ControllableConnectivity(Signal(online = false, metered = true))
        val (strategy, _) = scripted(lands)
        val manager = manager(strategy, connectivity)
        val phases = mutableListOf<DownloadPhase>()
        backgroundScope.launch {
            manager.events().collect { event ->
                (event.state as? DownloadState.Downloading)?.let { phases += it.phase }
            }
        }
        runCurrent()

        withDownloadOrigin(DownloadOrigin.AUTOMATIC) { manager.download(item) }
        runCurrent()
        connectivity.comeBack(metered = false)
        advanceTimeBy(RESUME_MS)
        runCurrent()

        val paused = phases.indexOfFirst { it is DownloadPhase.WaitingForSignal }
        val lookingUp = phases.indexOfFirst { it is DownloadPhase.LookingUp }
        assertTrue("the pause was announced: $phases", paused >= 0)
        assertTrue("looking up again was announced after the pause: $phases", lookingUp > paused)
    }

    @Test
    fun `a download that is waiting for a slot says how many are ahead, then that it is looking up`() = runTest {
        val strategy = DownloadStrategy { _, _, _ -> flow { awaitCancellation() } }
        val manager = manager(strategy)
        val ids = (1..6).map { media("ep-$it") }

        ids.forEach { manager.download(it) }
        runCurrent()

        assertTrue(manager.phaseOf(ids[0].id) is DownloadPhase.LookingUp)
        assertEquals(DownloadPhase.WaitingForSlot(ahead = 0, sinceMs = 0), manager.phaseOf(ids[4].id))
        assertEquals(DownloadPhase.WaitingForSlot(ahead = 1, sinceMs = 0), manager.phaseOf(ids[5].id))
    }

    @Test
    fun `once bytes arrive the row is receiving, not starting`() = runTest {
        val strategy = DownloadStrategy { _, _, _ ->
            flow {
                emit(DownloadState.Downloading(0, null))
                emit(DownloadState.Downloading(4_096, null))
                awaitCancellation()
            }
        }
        val manager = manager(strategy)

        manager.download(item)
        runCurrent()

        assertEquals(DownloadPhase.Receiving, manager.phaseOf(item.id))
    }

    @Test
    fun `Retry tapped on a paused download tries now rather than waiting out the delay`() = runTest {
        val (strategy, calls) = scripted(timesOut, lands)
        val manager = manager(strategy)
        manager.download(item)
        runCurrent()
        assertEquals(1, calls())

        manager.retry(item.id)
        runCurrent()

        assertEquals(2, calls())
        assertFalse(store.get(item.id) is DownloadState.Failed)
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `cancelling a paused download stops it for good`() = runTest {
        val (strategy, calls) = scripted(timesOut, lands)
        val manager = manager(strategy)
        manager.download(item)
        runCurrent()

        manager.cancel(item.id)
        advanceTimeBy(60 * 60_000)
        runCurrent()

        assertEquals(1, calls())
        assertEquals(DownloadState.NotDownloaded, store.get(item.id))
    }

    @Test
    fun `a paused download that the app dies during is started again, as asked for`() = runTest {
        val (strategy, calls) = scripted(lands)
        store.put(item.asPlayable(), DownloadState.Downloading(1_700, 4_000), audioOnly = true)

        val manager = manager(strategy)
        manager.recoverStranded()
        runCurrent()

        assertEquals(1, calls())
        assertTrue(store.get(item.id) is DownloadState.Downloaded)
    }

    private companion object {
        const val OFFLINE_TRIES = 6
        const val RESUME_MS = 5_000L
    }
}
