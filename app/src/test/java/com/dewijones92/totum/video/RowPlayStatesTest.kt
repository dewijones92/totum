package com.dewijones92.totum.video

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.innertube.feeds.AccountProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException
import java.util.concurrent.Executors

@OptIn(ExperimentalCoroutinesApi::class)
class RowPlayStatesTest {

    private val id = MediaItemId("abc")
    private val placeMs = MutableStateFlow(0L)
    private var reads = 0
    private val table: Flow<Map<MediaItemId, PlayState>> = placeMs.map { at ->
        reads++
        mapOf(id to PlayState.InProgress(at, LENGTH_MS))
    }

    private fun TestScope.states(
        saved: Flow<Map<MediaItemId, PlayState>> = table,
        watched: Flow<Map<String, AccountProgress>> = flowOf(emptyMap()),
        reconciled: Flow<Map<MediaItemId, Long>> = flowOf(emptyMap()),
    ) = RowPlayStates(
        savedHere = saved,
        watched = watched,
        reconciled = reconciled,
        scope = backgroundScope,
        work = StandardTestDispatcher(testScheduler),
    )

    private fun TestScope.follow(flow: Flow<*>) {
        backgroundScope.launch { flow.collect {} }
        runCurrent()
    }

    private fun TestScope.playForAMinute() {
        repeat(SAVES_A_MINUTE) {
            placeMs.value += SAVE_EVERY_MS
            runCurrent()
        }
    }

    @Test
    fun `a minute of playing reads the saved places once a save, however many follow them`() = runTest {
        val states = states()
        follow(states.savedNow)
        follow(states.rowsNow)
        follow(states.rows)
        follow(states.saved.drop(1))
        reads = 0

        playForAMinute()

        assertEquals(SAVES_A_MINUTE, reads)
    }

    @Test
    fun `followed each for itself, as before, the same minute read them four times over`() = runTest {
        repeat(FOLLOWERS_BEFORE) { follow(table) }
        reads = 0

        playForAMinute()

        assertEquals(FOLLOWERS_BEFORE * SAVES_A_MINUTE, reads)
    }

    @Test
    fun `a saved place is on the rows in the same moment, and each one of them arrives`() = runTest {
        val states = states()
        val seen = mutableListOf<PlayState?>()
        backgroundScope.launch { states.rows.collect { seen += it[id] } }
        runCurrent()
        val before = testScheduler.currentTime

        playForAMinute()

        assertEquals(before, testScheduler.currentTime)
        assertEquals((0..SAVES_A_MINUTE).map { PlayState.InProgress(it * SAVE_EVERY_MS, LENGTH_MS) }, seen)
        assertEquals(seen.last(), states.rowsNow.value[id])
    }

    @Test
    fun `the account's place is merged in, and an item with no news is left out`() = runTest {
        val watched = MutableStateFlow(mapOf("tv" to AccountProgress(300_000, LENGTH_MS)))
        val states = states(flowOf(mapOf(id to PlayState.Unplayed)), watched)
        follow(states.rows)

        assertEquals(mapOf(MediaItemId("tv") to PlayState.InProgress(300_000, LENGTH_MS)), states.rowsNow.value)
    }

    @Test
    fun `the first read is not a change, so starting the app does not start a backup`() = runTest {
        val slowTable = MutableSharedFlow<Map<MediaItemId, PlayState>>()
        val states = states(slowTable)
        var changes = 0
        backgroundScope.launch { states.saved.drop(1).collect { changes++ } }
        runCurrent()

        slowTable.emit(mapOf(id to PlayState.InProgress(SAVE_EVERY_MS, LENGTH_MS)))
        runCurrent()
        assertEquals(0, changes)

        slowTable.emit(mapOf(id to PlayState.Played))
        runCurrent()
        assertEquals(1, changes)
    }

    private fun <T> Flow<T>.failingAtRead(vararg failing: Int): Flow<T> {
        var read = 0
        return onEach { if (++read in failing) throw IOException("disk I/O error") }
    }

    @Test
    fun `a read of the saved places that fails is made again, and the places saved after it arrive`() = runTest {
        val states = states(saved = table.failingAtRead(1, 3))
        follow(states.rows)
        assertEquals("the first read failed", emptyMap<MediaItemId, PlayState>(), states.rowsNow.value)

        advanceTimeBy(READ_AGAIN_MS)
        assertEquals(PlayState.InProgress(0, LENGTH_MS), states.rowsNow.value[id])

        placeMs.value = SAVE_EVERY_MS
        advanceTimeBy(READ_AGAIN_MS)

        assertEquals(PlayState.InProgress(SAVE_EVERY_MS, LENGTH_MS), states.savedNow.value[id])
        assertEquals(PlayState.InProgress(SAVE_EVERY_MS, LENGTH_MS), states.rowsNow.value[id])
    }

    @Test
    fun `a failed read of the places used from the account is made again too`() = runTest {
        val states = states(reconciled = flowOf(emptyMap<MediaItemId, Long>()).failingAtRead(1))
        follow(states.rows)

        advanceTimeBy(READ_AGAIN_MS)

        assertEquals(PlayState.InProgress(0, LENGTH_MS), states.rowsNow.value[id])
    }

    @Test
    fun `the merge runs on the working thread, not on the one that follows it`() {
        val worker = Executors.newSingleThreadExecutor { Thread(it, "rows-worker") }.asCoroutineDispatcher()
        val scope = CoroutineScope(Dispatchers.Unconfined)
        val mergedOn = mutableSetOf<String>()
        val asked = object : AbstractMap<MediaItemId, Long>() {
            override val entries = emptySet<Map.Entry<MediaItemId, Long>>()

            override fun get(key: MediaItemId): Long? {
                mergedOn += Thread.currentThread().name.substringBefore(" @")
                return null
            }
        }
        try {
            val states = RowPlayStates(table, flowOf(emptyMap()), flowOf(asked), scope, worker)
            runBlocking { withTimeout(WAIT_MS) { states.rows.first() } }
            assertEquals(setOf("rows-worker"), mergedOn)
        } finally {
            scope.cancel()
            worker.close()
        }
    }

    private companion object {
        const val LENGTH_MS = 600_000L
        const val SAVE_EVERY_MS = 5_000L
        const val SAVES_A_MINUTE = 12
        const val FOLLOWERS_BEFORE = 4
        const val WAIT_MS = 10_000L
        const val READ_AGAIN_MS = 5_001L
    }
}
