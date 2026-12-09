package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.network.LinkHealth
import com.dewijones92.totum.data.network.LinkQuality
import com.dewijones92.totum.data.network.LinkTrouble
import com.dewijones92.totum.data.network.NetworkHealth
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ADownloadOnAWeakLinkTakesFewerAtOnceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeHealth(initial: LinkQuality) : NetworkHealth {
        val state = MutableStateFlow(LinkHealth(initial, metered = false))
        val troubles = mutableListOf<LinkTrouble>()

        override fun now(): LinkHealth = state.value

        override fun changes(): Flow<LinkHealth> = state

        override fun noteTrouble(trouble: LinkTrouble) {
            troubles += trouble
        }

        fun become(quality: LinkQuality) {
            state.value = LinkHealth(quality, metered = false)
        }
    }

    private fun media(n: Int) = MediaItem(
        id = MediaItemId("ep-$n"),
        sourceId = SourceId("feed-1"),
        title = "Episode $n",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/$n.mp3"),
    )

    private class Holding {
        val started = mutableListOf<String>()
        val release = CompletableDeferred<Unit>()
        var cancelled = 0
    }

    private fun Holding.strategy() = DownloadStrategy { item, target, _ ->
        flow {
            started += item.item.id.value
            emit(DownloadState.Downloading(1, 100))
            try {
                release.await()
            } catch (c: kotlinx.coroutines.CancellationException) {
                cancelled++
                throw c
            }
            emit(DownloadState.Downloaded(target.absolutePath))
        }
    }

    private fun TestScope.manager(strategy: DownloadStrategy, health: NetworkHealth) = DefaultDownloadManager(
        tempFolder.root,
        InMemoryDownloadStore(),
        strategy,
        backgroundScope,
        health = health,
        clockMs = { testScheduler.currentTime },
    )

    private suspend fun DefaultDownloadManager.startSix() {
        (1..SIX).forEach { download(media(it)) }
    }

    @Test
    fun `on a good link four download at once`() = runTest {
        val holding = Holding()
        val manager = manager(holding.strategy(), FakeHealth(LinkQuality.GOOD))

        manager.startSix()
        runCurrent()

        assertEquals(4, holding.started.size)
    }

    @Test
    fun `on a weak link only two download at once`() = runTest {
        val holding = Holding()
        val manager = manager(holding.strategy(), FakeHealth(LinkQuality.WEAK))

        manager.startSix()
        runCurrent()

        assertEquals(2, holding.started.size)
    }

    @Test
    fun `a link that turns weak lets the running four finish and holds back the next`() = runTest {
        val holding = Holding()
        val health = FakeHealth(LinkQuality.GOOD)
        val manager = manager(holding.strategy(), health)
        manager.startSix()
        runCurrent()
        assertEquals(4, holding.started.size)

        health.become(LinkQuality.WEAK)
        runCurrent()

        assertEquals("none of the four running was stopped", 0, holding.cancelled)
        assertEquals("and no fifth started", 4, holding.started.size)
    }

    @Test
    fun `a link that recovers lets the waiting downloads start again`() = runTest {
        val holding = Holding()
        val health = FakeHealth(LinkQuality.WEAK)
        val manager = manager(holding.strategy(), health)
        manager.startSix()
        runCurrent()
        assertEquals(2, holding.started.size)

        health.become(LinkQuality.GOOD)
        runCurrent()

        assertEquals(4, holding.started.size)
    }

    @Test
    fun `a network failure with a connection is reported to the health as evidence`() = runTest {
        val health = FakeHealth(LinkQuality.GOOD)
        val timesOut = DownloadStrategy { _, _, _ ->
            flowOf(DownloadState.Downloading(1, 100), DownloadState.Failed("Read timed out. (read timeout=45)"))
        }
        val manager = manager(timesOut, health)

        manager.download(media(1))
        runCurrent()

        assertTrue("the timeout is evidence about the link: ${health.troubles}", health.troubles.isNotEmpty())
        assertTrue(health.troubles.all { it == LinkTrouble.DOWNLOAD_NETWORK_FAILURE })
    }
}

private const val SIX = 6
