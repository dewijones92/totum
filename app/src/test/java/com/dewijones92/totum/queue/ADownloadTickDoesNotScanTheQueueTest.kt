package com.dewijones92.totum.queue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.placeholderTitleFor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.random.Random
import kotlin.time.Duration.Companion.minutes

@OptIn(ExperimentalCoroutinesApi::class)
class ADownloadTickDoesNotScanTheQueueTest {

    private class CountedRows(private val rows: List<QueueEntry>) : AbstractList<QueueEntry>() {
        val reads = AtomicInteger()
        val readOn: MutableSet<String> = ConcurrentHashMap.newKeySet()

        override val size: Int get() = rows.size

        override fun get(index: Int): QueueEntry {
            reads.incrementAndGet()
            readOn += Thread.currentThread().name
            return rows[index]
        }
    }

    private fun video(n: Int, title: String = "Video $n", complete: Boolean = true): PlayableItem {
        val url = HttpUrl.of("https://www.youtube.com/watch?v=video-%05d".format(n))
        return PlayableItem(
            MediaItem(
                id = MediaItemId("video-%05d".format(n)),
                sourceId = SourceId("feed"),
                title = title,
                publishedAt = if (complete) Instant.parse("2026-12-01T10:00:00Z") else null,
                duration = if (complete) 10.minutes else null,
                viewsText = if (complete) "1K views" else null,
                mediaUrl = url,
            ),
            PlayHandle.Video(url),
        )
    }

    @Test
    fun `a hundred progress ticks of a running download scan a queue of six thousand no more than once`() = runTest {
        val rows = CountedRows((0 until 6_000).map { QueueEntry(video(it)) })
        val running = video(9_000)
        val downloads = FakeDownloadManager()
        downloads.know(running)
        downloads.setDownloading(running.item.id, 0, 100)
        SharedMetadataRepair(
            MutableStateFlow(QueueSnapshot(entries = rows, currentIndex = 3_000)),
            downloads,
            { null },
            {},
            {},
            backgroundScope,
            io = EmptyCoroutineContext,
        ).start()
        runCurrent()
        assertEquals("one pass over the queue to begin with", 6_000, rows.reads.get())

        repeat(100) { tick ->
            downloads.setDownloading(running.item.id, tick.toLong(), 100)
            runCurrent()
        }

        assertEquals("a tick changes no item, so nothing is scanned for it", 6_000, rows.reads.get())
    }

    @Test
    fun `a download that starts while others tick is still noticed`() = runTest {
        val asked = mutableListOf<String>()
        val downloads = FakeDownloadManager()
        SharedMetadataRepair(
            MutableStateFlow(QueueSnapshot()),
            downloads,
            { null },
            {},
            {},
            backgroundScope,
            io = EmptyCoroutineContext,
            lengthOf = {
                asked += it.item.id.value
                null
            },
        ).start()
        runCurrent()
        val late = video(7).let { it.copy(item = it.item.copy(duration = null)) }
        downloads.know(late)
        downloads.setDownloading(late.item.id, 0, 100)
        runCurrent()

        assertEquals(listOf("video-00007"), asked)
    }

    @Test
    fun `the queue is read off the thread that started the repair`() {
        val main = Executors.newSingleThreadExecutor { Thread(it, "pretend-main") }
        val rows = CountedRows(listOf(QueueEntry(video(1, title = placeholderTitleFor(MediaItemId("video-00001"))))))
        val adopted = CompletableDeferred<String>()
        try {
            runBlocking {
                val scope = CoroutineScope(main.asCoroutineDispatcher() + Job())
                SharedMetadataRepair(
                    MutableStateFlow(QueueSnapshot(entries = rows, currentIndex = 0)),
                    FakeDownloadManager(),
                    { it.item.copy(title = "A real title") },
                    { adopted.complete(Thread.currentThread().name) },
                    {},
                    scope,
                ).start()
                val adoptedOn = withTimeout(10_000) { adopted.await() }
                assertTrue(adoptedOn, adoptedOn.startsWith("pretend-main"))
                scope.coroutineContext[Job]?.cancel()
            }
        } finally {
            main.shutdown()
        }
        assertTrue("read on ${rows.readOn}", rows.readOn.isNotEmpty())
        assertTrue("read on ${rows.readOn}", rows.readOn.none { it.startsWith("pretend-main") })
    }

    @Test
    fun `one pass finds the same items in the same order as a scan for each need`() {
        repeat(200) { seed ->
            val random = Random(seed)
            val queued = (0 until random.nextInt(0, 90)).map { someItem(random) }
            val stored = (0 until random.nextInt(0, 40)).map { someItem(random) }
            val held = HeldItems(all = stored, running = stored.filter { random.nextInt(4) == 0 })
            val snapshot = QueueSnapshot(
                entries = queued.map { QueueEntry(it) },
                currentIndex = if (queued.isEmpty()) -1 else random.nextInt(-1, queued.size),
            )

            assertEquals("seed $seed", oneScanForEachNeed(snapshot, held), repairCandidates(snapshot, held))
        }
    }

    private fun oneScanForEachNeed(snapshot: QueueSnapshot, held: HeldItems): List<PlayableItem> {
        val near = snapshot.entries.withIndex().filter { (i, _) -> i - snapshot.place in NEAR }.map { it.value.item }
        val everything = snapshot.entries.map { it.item } + held.all
        return listOf(
            everything.filter { it.needsATitle },
            (near + held.all).filter { it.needsADate },
            (near + held.all).filter { it.needsViews },
            everything.filter { it.needsAnArtist },
            everything.filter { it.needsAPoster },
            (near + held.running).filter { it.needsALength },
        ).flatten().distinctBy { it.item.id }
    }

    private fun someItem(random: Random): PlayableItem {
        val base = video(random.nextInt(60), complete = random.nextBoolean())
        return when (random.nextInt(5)) {
            0 -> base.copy(item = base.item.copy(title = placeholderTitleFor(base.item.id)))
            1 -> base.copy(item = base.item.copy(contentKind = MediaContentKind.MUSIC))
            2 -> base.copy(
                item = base.item.copy(sourceId = SourceId("torrent"), author = "A.Film.2025"),
                handle = PlayHandle.Podcast(),
            )
            else -> base
        }
    }
}
