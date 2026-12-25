package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.Connectivity
import com.dewijones92.totum.data.download.DefaultDownloadManager
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class DeadHostsAndTheAutomaticDownloadsTest {

    @get:Rule
    val temp = TemporaryFolder()

    private class Measured(val dead: Int, val failsAfterMs: Long, landedAtMs: Collection<Long>) {
        private val landed = landedAtMs.sorted()
        val count = landed.size
        val lastMs = landed.lastOrNull() ?: Long.MAX_VALUE

        override fun toString() =
            "dead hosts=$dead, each failing after ${failsAfterMs / MS_PER_S} s: $count of $GOOD good items landed in " +
                "${HORIZON_MS / MS_PER_MINUTE} min; the first after ${landed.firstOrNull()?.div(MS_PER_S)} s, " +
                "the middle one after ${landed.getOrNull(landed.size / 2)?.div(MS_PER_S)} s, " +
                "the last after ${landed.lastOrNull()?.div(MS_PER_S)} s"
    }

    private fun entry(id: String) = QueueEntry(
        PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("feed"),
                title = id,
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://example.test/$id.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
    )

    private fun measure(dead: Int, failsAfterMs: Long): Measured {
        val landedAt = mutableMapOf<String, Long>()
        runTest(StandardTestDispatcher()) {
            val strategy = DownloadStrategy { item, target, _ ->
                flow {
                    val id = item.item.id.value
                    if (id.startsWith(DEAD)) {
                        delay(failsAfterMs)
                        emit(DownloadState.Failed("Read timed out"))
                    } else {
                        delay(GOOD_TAKES_MS)
                        landedAt[id] = testScheduler.currentTime
                        emit(DownloadState.Downloaded(target.absolutePath))
                    }
                }
            }
            val downloads = DefaultDownloadManager(
                temp.newFolder(),
                JsonDownloadStore(temp.newFile()),
                strategy,
                backgroundScope,
                connectivity = Connectivity.ALWAYS_ONLINE,
                clockMs = { testScheduler.currentTime },
            )
            val queued = (1..dead).map { entry("$DEAD$it") } + (1..GOOD).map { entry("good-$it") }
            QueueAutoDownloader(
                queue = MutableStateFlow(QueueSnapshot(queued)),
                downloads = downloads,
                scope = backgroundScope,
                isEnabled = { true },
                isAllowedOnThisNetwork = { true },
            ).start()
            advanceTimeBy(HORIZON_MS)
        }
        return Measured(dead, failsAfterMs, landedAt.values).also { println("dewidebug measured: $it") }
    }

    @Test
    fun `eight hosts that never answer hold the good items back, and seven do not`() {
        val none = measure(dead = 0, failsAfterMs = TIMES_OUT_MS)
        val seven = measure(dead = QueueAutoDownloader.MAX_PARKED - 1, failsAfterMs = TIMES_OUT_MS)
        val eight = measure(dead = QueueAutoDownloader.MAX_PARKED, failsAfterMs = TIMES_OUT_MS)
        val refusing = measure(dead = QueueAutoDownloader.MAX_PARKED, failsAfterMs = REFUSES_MS)

        val all = listOf(none, seven, eight, refusing).joinToString("\n")
        assertEquals(all, GOOD, none.count)
        assertEquals(all, GOOD, seven.count)
        assertTrue(all, eight.lastMs > seven.lastMs)
        assertTrue(all, refusing.lastMs > seven.lastMs)
    }

    private companion object {
        const val DEAD = "dead-"
        const val GOOD = 60
        const val GOOD_TAKES_MS = 10_000L
        const val TIMES_OUT_MS = 20_000L
        const val REFUSES_MS = 1_000L
        const val MS_PER_S = 1_000L
        const val MS_PER_MINUTE = 60_000L
        const val HORIZON_MS = 24 * 60 * MS_PER_MINUTE
    }
}
