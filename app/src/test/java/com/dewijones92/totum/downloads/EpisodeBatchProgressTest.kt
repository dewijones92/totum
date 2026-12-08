package com.dewijones92.totum.downloads

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.DownloadPhase
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.home.FakeHomeApi
import com.dewijones92.totum.downloads.home.HomeDownloads
import com.dewijones92.totum.downloads.home.NoHomeNotices
import com.dewijones92.totum.downloads.home.Pacing
import com.dewijones92.totum.downloads.home.PhoneSide
import com.dewijones92.totum.operations.Ended
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.DownloadChoice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeBatchProgressTest {

    private fun video(id: String) = PlayableItem(
        MediaItem(
            id = MediaItemId(id),
            sourceId = SourceId("s"),
            title = id,
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.test/$id"),
        ),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    )

    private val ask = EpisodeDownloads.Ask("Peppa", listOf(video("aaaaaaaaaaa"), video("bbbbbbbbbbb")))
    private val everything = ask.items.mapTo(mutableSetOf()) { it.item.id }

    @Test
    fun `a batch shows on the strip until every episode is on the phone, then says how many`() = runTest {
        val operations = Operations(clock = { 0L })
        val ended = mutableListOf<Ended>()
        val collector = launch { operations.ended.collect { ended += it } }
        testScheduler.advanceUntilIdle()

        EpisodeDownloads(FakeDownloadManager(), this, operations).start(ask, everything, DownloadChoice.Sound)
        testScheduler.advanceUntilIdle()

        assertTrue(operations.running.value.isEmpty())
        assertEquals(OperationKind.DOWNLOAD_BATCH, ended.single().kind)
        assertEquals(OperationEnd.Done(2), ended.single().end)
        collector.cancel()
    }

    @Test
    fun `the strip says how many episodes are waiting for signal, and stops saying so when they go on`() = runTest {
        val fake = FakeDownloadManager()
        val held = object : DownloadManager by fake {
            override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?) =
                fake.setDownloading(
                    item.item.id,
                    0,
                    null,
                    DownloadPhase.WaitingForSignal(sinceMs = 0, bytesKept = 0),
                )
        }
        val operations = Operations(clock = { 0L })
        val batchScope = CoroutineScope(StandardTestDispatcher(testScheduler))
        EpisodeDownloads(held, batchScope, operations, pausedNote = { "⏸️ $it paused" }).start(
            ask,
            everything,
            DownloadChoice.Sound,
        )
        testScheduler.advanceUntilIdle()

        assertEquals("⏸️ 2 paused", operations.running.value.single().detail)

        fake.setDownloading(MediaItemId("aaaaaaaaaaa"), 10, 100)
        fake.setDownloading(MediaItemId("bbbbbbbbbbb"), 10, 100)
        testScheduler.advanceUntilIdle()

        assertNull(operations.running.value.single().detail)
    }

    @Test
    fun `cancel from the strip stops the episodes still downloading`() = runTest {
        val fake = FakeDownloadManager()
        val slow = object : DownloadManager by fake {
            override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?) =
                fake.setDownloading(item.item.id, 0, null)
        }
        val operations = Operations(clock = { 0L })
        val ended = mutableListOf<Ended>()
        val collector = launch { operations.ended.collect { ended += it } }
        testScheduler.advanceUntilIdle()

        EpisodeDownloads(slow, this, operations).start(ask, everything, DownloadChoice.Sound)
        testScheduler.advanceUntilIdle()
        val live = operations.running.value.single()
        assertEquals(listOf(0, 2), listOf(live.step, live.steps))

        operations.cancel(live.id)
        testScheduler.advanceUntilIdle()

        assertEquals(everything, fake.cancelled.toSet())
        assertEquals(OperationEnd.Cancelled(playing = false), ended.single().end)
        collector.cancel()
    }

    @Test
    fun `cancel from the strip also stops an episode the Pi is downloading, and remembers it`() = runTest {
        val fake = FakeDownloadManager()
        val slow = object : DownloadManager by fake {
            override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?) =
                fake.setDownloading(item.item.id, 0, null)
        }
        val api = FakeHomeApi()
        val atHome = MediaItemId("zzzzzzzzzzz")
        api.listed = listOf(
            HomeJob(atHome.value, video(atHome.value).toBackup(), HomeJobState.DOWNLOADING, false, 5, 10),
        )
        val operations = Operations(clock = { 0L })
        val home = HomeDownloads(
            api,
            PhoneSide({ null }, { emptyList() }, { true }),
            fake,
            operations,
            NoHomeNotices,
            backgroundScope,
            Pacing(pollMs = 1_000, idleMs = 600_000),
        )
        home.refresh("running at home")
        val batch = EpisodeDownloads.Ask("Peppa", listOf(video("aaaaaaaaaaa"), video(atHome.value)))
        val wanted = batch.items.mapTo(mutableSetOf()) { it.item.id }
        testScheduler.advanceUntilIdle()
        EpisodeDownloads(slow, this, operations, home).start(batch, wanted, DownloadChoice.Sound)
        testScheduler.advanceUntilIdle()
        val live = operations.running.value.single { it.kind == OperationKind.DOWNLOAD_BATCH }

        operations.cancel(live.id)
        testScheduler.advanceUntilIdle()
        testScheduler.advanceTimeBy(100)
        testScheduler.runCurrent()

        assertEquals(wanted, fake.cancelled.toSet())
        assertEquals("the Pi is told too: ${api.cancelled}", listOf(atHome.value), api.cancelled.distinct())
    }
}
