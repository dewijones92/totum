package com.dewijones92.totum.queue

import com.dewijones92.totum.backup.BackupService
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.Backup
import com.dewijones92.totum.data.backup.BackupQueueGroup
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.history.fake.InMemoryPlayHistoryStore
import com.dewijones92.totum.data.playlist.fake.InMemoryLocalPlaylistStore
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.QueueStore
import com.dewijones92.totum.data.sponsorblock.SkipSegmentSource
import com.dewijones92.totum.data.subscription.fake.InMemorySubscriptionStore
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.history.fake.FakeYouTubeWatchHistory
import com.dewijones92.totum.playback.fake.FakePlaybackController
import com.dewijones92.totum.playback.fake.InMemoryPlaybackProgressStore
import com.dewijones92.totum.video.VideoPlaybackLauncher
import com.dewijones92.totum.video.VideoResolver
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ARestoredQueueIsTheRunningQueueTest {

    private val dispatcher = StandardTestDispatcher()
    private val controller = FakePlaybackController()
    private val sentToWatchLater = mutableListOf<String>()
    private val refreshed = mutableListOf<String>()

    private fun item(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("show"),
            title = "Title $id",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private fun rows(vararg ids: String) = ids.map { QueueEntry(item(it)) }

    private class Disk(var stored: QueueSnapshot, open: Boolean = true) : QueueStore {
        val opened = CompletableDeferred<Unit>().apply { if (open) complete(Unit) }

        override suspend fun load(): QueueSnapshot = stored.also { opened.await() }

        override suspend fun save(snapshot: QueueSnapshot) {
            stored = snapshot
        }
    }

    private fun QueueSnapshot.ids() = entries.map { it.item.item.id.value }

    private fun TestScope.queueOn(store: QueueStore): Pair<PlaybackQueue, CoroutineScope> {
        val work = CoroutineScope(coroutineContext + SupervisorJob())
        val queue = PlaybackQueue(
            controller = controller,
            launcher = VideoPlaybackLauncher(
                VideoResolver(FakeYtDlpEngine(), SkipSegmentSource { emptyList() }),
                controller,
                FakeYouTubeWatchHistory(),
                InMemoryPlayHistoryStore(),
            ),
            scope = work,
            store = store,
            onQueuedByUser = { sentToWatchLater += it.item.id.value },
            clock = { testScheduler.currentTime },
            refresh = { refreshed += it.item.id.value },
        )
        return queue to work
    }

    @Test
    fun `something added after a restore joins the restored queue, and a restart shows both`() = runTest(dispatcher) {
        val disk = Disk(QueueSnapshot(rows("old1", "old2")))
        val (queue, work) = queueOn(disk)
        runCurrent()

        val done = queue.restore(rows("b1", "b2"))
        queue.enqueue(item("later"))
        advanceUntilIdle()

        assertEquals(2, (done as QueueRestored.Now).size)
        assertEquals(listOf("b1", "b2", "later"), queue.state.value.ids())
        assertEquals(listOf("b1", "b2", "later"), disk.stored.ids())
        work.cancel()
    }

    @Test
    fun `the rows go in as they are given, groups and order kept, with no date added made up`() = runTest(dispatcher) {
        val (queue, work) = queueOn(Disk(QueueSnapshot(rows("old"))))
        runCurrent()
        val group = QueueGroup("g", "A run")
        val given = listOf(QueueEntry(item("z"), group), QueueEntry(item("a"), group), QueueEntry(item("m")))

        queue.restore(given)

        assertEquals(given, queue.state.value.entries)
        work.cancel()
    }

    @Test
    fun `what is playing carries on, and the cursor goes to its row in the restored queue`() = runTest(dispatcher) {
        val (queue, work) = queueOn(Disk(QueueSnapshot(rows("a", "b"))))
        runCurrent()
        queue.playNow(item("b"))
        advanceUntilIdle()
        val played = controller.played.toList()

        queue.restore(rows("x", "b", "y"))
        advanceUntilIdle()

        assertEquals(listOf("x", "b", "y"), queue.state.value.ids())
        assertEquals("b", queue.state.value.current?.item?.item?.id?.value)
        assertEquals(played, controller.played.toList())
        work.cancel()
    }

    @Test
    fun `what is playing stays as the first row when the backup lacks it`() = runTest(dispatcher) {
        val (queue, work) = queueOn(Disk(QueueSnapshot(rows("a", "b"))))
        runCurrent()
        queue.playNow(item("b"))
        advanceUntilIdle()
        val played = controller.played.toList()

        val done = queue.restore(rows("x", "y"))
        advanceUntilIdle()

        assertEquals(listOf("b", "x", "y"), queue.state.value.ids())
        assertEquals(0, queue.state.value.currentIndex)
        assertEquals(3, (done as QueueRestored.Now).size)
        assertEquals(played, controller.played.toList())
        work.cancel()
    }

    @Test
    fun `Undo brings the old rows and the old cursor back and starts nothing`() = runTest(dispatcher) {
        val disk = Disk(QueueSnapshot(rows("a", "b", "c")))
        val (queue, work) = queueOn(disk)
        runCurrent()
        queue.playNow(item("b"))
        advanceUntilIdle()
        val before = queue.state.value
        val played = controller.played.toList()

        val done = queue.restore(rows("x", "y")) as QueueRestored.Now
        assertTrue(done.undo())
        advanceUntilIdle()

        assertEquals(before.ids(), queue.state.value.ids())
        assertEquals(before.currentIndex, queue.state.value.currentIndex)
        assertEquals(before.ids(), disk.stored.ids())
        assertEquals(played, controller.played.toList())
        work.cancel()
    }

    @Test
    fun `Undo is refused once the restored queue has changed`() = runTest(dispatcher) {
        val (queue, work) = queueOn(Disk(QueueSnapshot(rows("a"))))
        runCurrent()

        val done = queue.restore(rows("x", "y")) as QueueRestored.Now
        queue.enqueue(item("later"))

        assertFalse(done.undo())
        assertEquals(listOf("x", "y", "later"), queue.state.value.ids())
        work.cancel()
    }

    @Test
    fun `a queue that loads too late does not put its old rows over the restored ones`() = runTest(dispatcher) {
        val disk = Disk(QueueSnapshot(rows("old1", "old2")), open = false)
        val (queue, work) = queueOn(disk)
        val restoring = async { queue.restore(rows("b1", "b2")) }

        advanceTimeBy(QueueLoadGuard.DEFAULT_WAIT_MS + 1)
        runCurrent()
        assertEquals(QueueRestored.AfterARestart(2), restoring.await())

        disk.opened.complete(Unit)
        advanceUntilIdle()
        queue.enqueue(item("later"))
        advanceUntilIdle()

        assertEquals(listOf("b1", "b2"), disk.stored.ids())
        assertFalse("old1" in queue.state.value.ids())
        work.cancel()
    }

    @Test
    fun `a restore starts no playback and no download, and the cancels are back before the rows are in`() =
        runTest(dispatcher) {
            val (queue, work) = queueOn(Disk(QueueSnapshot()))
            runCurrent()
            val downloads = FakeDownloadManager()
            var cancelledWhenTheRowsWentIn: Set<MediaItemId>? = null
            val service = serviceWith(downloads) {
                cancelledWhenTheRowsWentIn = downloads.cancelledByUser.value
                queue.restore(it)
            }

            val summary = service.restore(
                Backup(
                    createdAtEpochMs = 0,
                    appVersion = "test",
                    queue = listOf(item("x").toBackup(), item("y").toBackup()),
                    cancelledDownloads = listOf("x"),
                ),
            )
            advanceUntilIdle()

            assertEquals(2, (summary.queue as QueueRestored.Now).size)
            assertEquals(listOf("x", "y"), queue.state.value.ids())
            assertEquals(emptyList<String>(), controller.played.toList())
            assertEquals(emptyList<Pair<MediaItemId, Boolean>>(), downloads.requested)
            assertEquals(emptyList<String>(), sentToWatchLater)
            assertEquals(emptyList<String>(), refreshed)
            assertEquals(setOf(MediaItemId("x")), cancelledWhenTheRowsWentIn)
            work.cancel()
        }

    @Test
    fun `a backup's groups come back round what is playing, an empty one is not made, and Undo takes them away`() =
        runTest(dispatcher) {
            val (queue, work) = queueOn(Disk(QueueSnapshot(rows("a", "b"))))
            runCurrent()
            queue.playNow(item("b"))
            advanceUntilIdle()
            val before = queue.state.value

            val summary = serviceWith(FakeDownloadManager()) { queue.restore(it) }.restore(
                Backup(
                    createdAtEpochMs = 0,
                    appVersion = "test",
                    queue = listOf("x", "b", "y").map { item(it).toBackup() },
                    queueGroups = listOf(
                        BackupQueueGroup("g", "Bluey", listOf("x", "b")),
                        BackupQueueGroup("gone", "Nothing left", listOf("lost")),
                    ),
                ),
            )
            advanceUntilIdle()

            val bluey = QueueGroup("g", "Bluey")
            assertEquals(listOf("x", "b", "y"), queue.state.value.ids())
            assertEquals(listOf(bluey, bluey, null), queue.state.value.entries.map { it.group })
            assertEquals("b", queue.state.value.current?.item?.item?.id?.value)

            assertTrue((summary.queue as QueueRestored.Now).undo())
            advanceUntilIdle()

            assertEquals(before.ids(), queue.state.value.ids())
            assertTrue(queue.state.value.entries.all { it.group == null })
            assertEquals(before.currentIndex, queue.state.value.currentIndex)
            work.cancel()
        }

    @Test
    fun `a backup whose queue rows cannot be read leaves the running queue alone`() = runTest(dispatcher) {
        val (queue, work) = queueOn(Disk(QueueSnapshot(rows("mine"), currentIndex = 0)))
        advanceUntilIdle()
        val broken = item("lost").copy(handle = PlayHandle.Video(HttpUrl.of("https://video.test/lost"))).toBackup()
            .copy(handle = null)

        val summary = serviceWith(FakeDownloadManager()) { queue.restore(it) }
            .restore(Backup(createdAtEpochMs = 0, appVersion = "test", queue = listOf(broken)))
        advanceUntilIdle()

        assertNull(summary.queue)
        assertEquals(listOf("mine"), queue.state.value.ids())
        work.cancel()
    }

    private fun serviceWith(
        downloads: FakeDownloadManager,
        runningQueue: suspend (List<QueueEntry>) -> QueueRestored,
    ) = BackupService(
        subscriptions = InMemorySubscriptionStore(),
        playlists = InMemoryLocalPlaylistStore(),
        queueStore = Disk(QueueSnapshot()),
        progress = InMemoryPlaybackProgressStore(),
        settings = object : BackupService.BackupSettings {
            override fun export() = emptyMap<String, String>()
            override fun restore(values: Map<String, String>) = Unit
        },
        appVersion = "test",
        extras = BackupService.Extras(downloads = downloads, runningQueue = runningQueue),
    )
}
