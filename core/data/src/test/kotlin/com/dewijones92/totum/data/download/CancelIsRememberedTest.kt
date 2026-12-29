package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class CancelIsRememberedTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val id = MediaItemId("ep-1")

    private val item = MediaItem(
        id = id,
        sourceId = SourceId("feed"),
        title = "An episode",
        publishedAt = null,
        duration = null,
    ).asPlayable()

    private class HeldStrategy : DownloadStrategy {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<DownloadState>()

        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> = flow {
            target.parentFile?.mkdirs()
            target.writeText("half a podcast")
            emit(DownloadState.Downloading(0, 1_000))
            started.complete(Unit)
            emit(release.await())
        }

        fun finish() {
            release.complete(DownloadState.Downloaded("/done", audioOnly = false))
        }
    }

    private fun manager(strategy: DownloadStrategy, scope: TestScope) =
        DefaultDownloadManager(temp.root, InMemoryDownloadStore(), strategy, scope)

    private suspend fun startedAndCancelled(manager: DownloadManager, strategy: HeldStrategy) {
        manager.download(item)
        strategy.started.await()
        manager.cancel(id)
    }

    @Test
    fun `cancelling a running download is remembered`() = runTest {
        val strategy = HeldStrategy()
        val manager = manager(strategy, this)

        startedAndCancelled(manager, strategy)
        advanceUntilIdle()

        assertEquals(setOf(id), manager.cancelledByUser.value)
    }

    @Test
    fun `cancelling something that is not running remembers nothing`() = runTest {
        val manager = manager(HeldStrategy(), this)

        manager.cancel(id)
        advanceUntilIdle()

        assertTrue(manager.cancelledByUser.value.isEmpty())
    }

    @Test
    fun `an automatic download does not clear the memory, a download by hand does`() = runTest {
        val strategy = HeldStrategy()
        val manager = manager(strategy, this)
        startedAndCancelled(manager, strategy)

        withDownloadOrigin(DownloadOrigin.AUTOMATIC) { manager.download(item, audioOnly = true) }
        assertEquals("the automatic pass must not undo a cancel", setOf(id), manager.cancelledByUser.value)
        manager.cancel(id)
        advanceUntilIdle()

        manager.download(item)
        strategy.finish()
        advanceUntilIdle()

        assertTrue("a tap on Download is a fresh ask", manager.cancelledByUser.value.isEmpty())
    }

    @Test
    fun `a Wi-Fi only copy is neither the automatic pass nor a tap, so it leaves the memory alone`() = runTest {
        val strategy = HeldStrategy()
        val manager = manager(strategy, this)
        startedAndCancelled(manager, strategy)

        withDownloadOrigin(DownloadOrigin.WIFI_ONLY) { manager.download(item) }
        strategy.finish()
        advanceUntilIdle()

        assertEquals(setOf(id), manager.cancelledByUser.value)
    }

    @Test
    fun `deleting the item forgets the cancel`() = runTest {
        val strategy = HeldStrategy()
        val manager = manager(strategy, this)
        startedAndCancelled(manager, strategy)

        manager.delete(id)
        advanceUntilIdle()

        assertTrue(manager.cancelledByUser.value.isEmpty())
    }

    @Test
    fun `an item that left the queue can be forgotten, and the others stay`() = runTest {
        val strategy = HeldStrategy()
        val manager = manager(strategy, this)
        startedAndCancelled(manager, strategy)
        val other = item.copy(item = item.item.copy(id = MediaItemId("ep-2")))
        manager.download(other)
        strategy.started.await()
        manager.cancel(other.item.id)
        advanceUntilIdle()
        assertEquals(setOf(id, other.item.id), manager.cancelledByUser.value)

        manager.forgetCancelled(listOf(id))

        assertEquals(setOf(other.item.id), manager.cancelledByUser.value)
    }

    @Test
    fun `a cancel made away from the phone is remembered like any other, and a tap on Download forgets it`() =
        runTest {
            val strategy = HeldStrategy()
            val manager = manager(strategy, this)

            manager.rememberCancelled(listOf(id))
            assertEquals(setOf(id), manager.cancelledByUser.value)

            manager.download(item)
            strategy.finish()
            advanceUntilIdle()

            assertTrue(manager.cancelledByUser.value.isEmpty())
        }

    @Test
    fun `a cancel remembered away from the phone survives the app restarting`() = runTest {
        val manager = manager(HeldStrategy(), this)
        manager.rememberCancelled(listOf(id))
        manager.cancelsWritten()

        assertEquals(setOf(id), manager(HeldStrategy(), this).cancelledByUser.value)
    }

    @Test
    fun `cancelling a group says once how many were running, not once per member`() = runTest {
        val strategy = HeldStrategy()
        val manager = manager(strategy, this)
        manager.download(item)
        strategy.started.await()
        val others = (2..5).map { MediaItemId("ep-$it") }
        val lines = mutableListOf<String>()
        val previous = Diag.sink
        Diag.sink = Diag.Sink { _, _, message, _ -> lines += message }
        try {
            manager.cancelAll(listOf(id) + others)
        } finally {
            Diag.sink = previous
        }

        val nothing = lines.filter { "nothing was running" in it }
        assertEquals("no line per member that had nothing running: $nothing", 0, nothing.size)
        val summary = lines.single { "cancel of 5 item(s)" in it }
        assertTrue(summary, "1 stopped" in summary && "4 had nothing running" in summary)
        assertEquals(setOf(id), manager.cancelledByUser.value)
    }

    @Test
    fun `the memory survives the app restarting`() = runTest {
        val strategy = HeldStrategy()
        startedAndCancelled(manager(strategy, this), strategy)
        advanceUntilIdle()

        val afterRestart = manager(HeldStrategy(), this)

        assertEquals(setOf(id), afterRestart.cancelledByUser.value)
    }
}
