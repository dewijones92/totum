package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class ALateFinishDoesNotReleaseANewerDownloadTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val item = MediaItem(
        id = MediaItemId("ep-1"),
        sourceId = SourceId("feed"),
        title = "An episode",
        publishedAt = null,
        duration = null,
    ).asPlayable()

    private class EveryCallHeld : DownloadStrategy {
        val stopped = mutableListOf<Boolean>()

        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> = flow {
            val call = stopped.size
            stopped += false
            emit(DownloadState.Downloading(0, 1_000))
            try {
                awaitCancellation()
            } finally {
                stopped[call] = true
            }
        }
    }

    private class Parking(private val delegate: CoroutineDispatcher) : CoroutineDispatcher() {
        var holding = false
        val parked = ArrayDeque<Pair<CoroutineContext, Runnable>>()

        override fun dispatch(context: CoroutineContext, block: Runnable) {
            if (holding) parked.addLast(context to block) else delegate.dispatch(context, block)
        }

        fun releaseOne() {
            val (context, block) = parked.removeFirst()
            delegate.dispatch(context, block)
        }

        fun releaseAll() {
            while (parked.isNotEmpty()) releaseOne()
        }
    }

    private class Rig(
        val manager: DefaultDownloadManager,
        val strategy: EveryCallHeld,
        val parking: Parking,
        val scope: CoroutineScope,
    )

    private fun TestScope.rig(): Rig {
        val parking = Parking(StandardTestDispatcher(testScheduler))
        val scope = CoroutineScope(parking + SupervisorJob())
        val strategy = EveryCallHeld()
        val manager = DefaultDownloadManager(temp.root, InMemoryDownloadStore(), strategy, scope)
        return Rig(manager, strategy, parking, scope)
    }

    private suspend fun TestScope.cancelledThenAskedAgainWhileTheFirstFinishIsStillPending(rig: Rig) {
        rig.manager.download(item)
        runCurrent()
        assertEquals("the first download started", listOf(false), rig.strategy.stopped)

        rig.parking.holding = true
        val cancelling = launch { rig.manager.cancel(item.item.id) }
        runCurrent()
        while (rig.parking.parked.size > 1 || !cancelling.isCompleted) {
            rig.parking.releaseOne()
            runCurrent()
        }
        assertEquals("only the first job's late finish is held back", 1, rig.parking.parked.size)
        assertEquals(listOf(true), rig.strategy.stopped)

        rig.manager.download(item)
        rig.parking.releaseOne()
        runCurrent()
        rig.parking.holding = false
        rig.parking.releaseAll()
        runCurrent()
        assertEquals("the second download started", listOf(true, false), rig.strategy.stopped)
    }

    @Test
    fun `a cancel after the first download's late finish stops the second download`() = runTest {
        val rig = rig()
        cancelledThenAskedAgainWhileTheFirstFinishIsStillPending(rig)

        rig.manager.cancel(item.item.id)
        runCurrent()

        assertEquals("the second download was stopped", listOf(true, true), rig.strategy.stopped)
        rig.scope.cancel()
    }

    @Test
    fun `a second download running after the first download's late finish is not stranded`() = runTest {
        val rig = rig()
        cancelledThenAskedAgainWhileTheFirstFinishIsStillPending(rig)

        val found = rig.manager.recoverStranded()

        assertEquals("nothing is stranded: $found", 0, found.count)
        rig.scope.cancel()
    }
}
