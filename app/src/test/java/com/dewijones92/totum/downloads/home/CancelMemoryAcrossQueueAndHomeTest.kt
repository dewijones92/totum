package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.DownloadCancel
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.queue.QueueAutoDownloader
import com.dewijones92.totum.settings.DownloadChoice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CancelMemoryAcrossQueueAndHomeTest {

    private class Notices : HomeNotices {
        override fun started(title: String) = Unit
        override fun ready(title: String) = Unit
        override fun refused(title: String, why: String) = Unit
        override fun problem(key: String, text: String) = Unit
        override fun noRoomOnPhone(title: String, needsBytes: Long, hasBytes: Long) = Unit
    }

    private val dispatcher = StandardTestDispatcher()
    private val api = FakeHomeApi()
    private val local = FakeDownloadManager()
    private val queue = MutableStateFlow(QueueSnapshot())
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)

    private val film = MediaItemId("abcdefghijk")
    private val control = MediaItemId("lmnopqrstuv")
    private val queued = MediaItemId("wxyzabcdefg")

    private fun playable(id: MediaItemId) = PlayableItem(
        MediaItem(
            id = id,
            sourceId = SourceId("s"),
            title = "Item ${id.value}",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://example.test/${id.value}.mp3"),
        ),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=${id.value}")),
    )

    private fun job(id: MediaItemId, state: HomeJobState) =
        HomeJob(id.value, playable(id).toBackup(), state, audioOnly = false, bytes = 5, totalBytes = 10)

    private fun home(scope: CoroutineScope, phone: DownloadManager = local) = HomeDownloads(
        api,
        PhoneSide({ tokens }, { listOf(PhoneDecoder("avc", 1080, true)) }, { true }, copyOnWifi = { true }),
        phone,
        Operations(),
        Notices(),
        scope,
        Pacing(pollMs = 1_000, idleMs = 600_000),
    )

    private fun downloader() = QueueAutoDownloader(
        queue = queue,
        downloads = local,
        scope = CoroutineScope(dispatcher),
        isEnabled = { true },
        isAllowedOnThisNetwork = { true },
    )

    @Test
    fun `a queue pass does not forget the cancel of a film the queue never held, so the follower still leaves it`() =
        runTest(dispatcher) {
            val home = home(backgroundScope)
            local.setDownloading(film, 10, 1_000)
            local.cancel(film)
            api.listed = listOf(job(film, HomeJobState.DONE), job(control, HomeJobState.DONE))
            queue.value = QueueSnapshot(listOf(QueueEntry(playable(queued))))
            downloader().start()
            advanceUntilIdle()

            home.refresh("after the queue pass")
            advanceUntilIdle()

            assertEquals(
                "the other ready film is copied, which proves the follower would have copied this one",
                listOf(control),
                local.requested.map { it.first }.filter { it == film || it == control },
            )
            assertEquals(setOf(film), local.cancelledByUser.value)
        }

    @Test
    fun `a cancel is forgotten once the queue has held the item and then dropped it`() = runTest(dispatcher) {
        local.setDownloading(film, 10, 1_000)
        local.cancel(film)
        downloader().start()
        queue.value = QueueSnapshot(listOf(QueueEntry(playable(film)), QueueEntry(playable(queued))))
        advanceUntilIdle()
        assertEquals(setOf(film), local.cancelledByUser.value)

        queue.value = QueueSnapshot(listOf(QueueEntry(playable(queued))))
        advanceUntilIdle()

        assertTrue(local.cancelledByUser.value.isEmpty())
    }

    @Test
    fun `a queued item cancelled while the Pi was downloading it is not fetched to the phone by the next pass`() =
        runTest(dispatcher) {
            val home = home(backgroundScope)
            val cancel = DownloadCancel(local, home, backgroundScope)
            api.listed = listOf(job(film, HomeJobState.DOWNLOADING))
            queue.value = QueueSnapshot(listOf(QueueEntry(playable(film))))
            home.refresh("running at home")

            cancel.cancel(film, "a test")
            advanceUntilIdle()
            api.listed = emptyList()
            home.refresh("gone from home")
            downloader().start()
            advanceUntilIdle()

            assertEquals(listOf(film.value), api.cancelled)
            assertEquals(setOf(film), local.cancelledByUser.value)
            assertTrue("the queue must not fetch it: ${local.requested}", local.requested.isEmpty())
        }

    @Test
    fun `sending an item home by hand forgets its cancel, the queue's own send ahead does not`() =
        runTest(dispatcher) {
            val home = home(backgroundScope)
            local.rememberCancelled(listOf(film))

            home.start(playable(film), DownloadChoice.Sound, automatic = true)
            advanceUntilIdle()
            assertEquals("the automatic send ahead leaves the memory", setOf(film), local.cancelledByUser.value)

            home.start(playable(film), DownloadChoice.Sound)
            advanceUntilIdle()
            assertTrue("a send by hand is a fresh ask", local.cancelledByUser.value.isEmpty())
        }

    @Test
    fun `the Pi is asked to stop only when the cancel is on the disk, though it is known at once`() =
        runTest(dispatcher) {
            val disk = CompletableDeferred<Unit>()
            val phone = object : DownloadManager by local {
                override suspend fun cancelsWritten() = disk.await()
            }
            val home = home(backgroundScope, phone)
            api.listed = listOf(job(film, HomeJobState.DOWNLOADING))
            home.refresh("running")

            home.cancelRunning(listOf(film), "a test")
            runCurrent()

            assertEquals(setOf(film), local.cancelledByUser.value)
            assertEquals(emptyList<String>(), api.cancelled)
            disk.complete(Unit)
            runCurrent()
            assertEquals(listOf(film.value), api.cancelled)
        }

    @Test
    fun `one that is asked for again while its cancel is being written is not stopped`() = runTest(dispatcher) {
        val disk = CompletableDeferred<Unit>()
        val phone = object : DownloadManager by local {
            override suspend fun cancelsWritten() = disk.await()
        }
        val home = home(backgroundScope, phone)
        api.listed = listOf(job(film, HomeJobState.DOWNLOADING), job(control, HomeJobState.DOWNLOADING))
        home.refresh("running")

        home.cancelRunning(listOf(film, control), "a test")
        runCurrent()
        home.start(playable(film), DownloadChoice.Sound)
        runCurrent()
        disk.complete(Unit)
        runCurrent()

        assertEquals("only the other one", listOf(control.value), api.cancelled)
    }

    @Test
    fun `one whose cancel the queue forgets, as it left the queue, is stopped all the same`() = runTest(dispatcher) {
        val disk = CompletableDeferred<Unit>()
        val phone = object : DownloadManager by local {
            override suspend fun cancelsWritten() = disk.await()
        }
        val home = home(backgroundScope, phone)
        api.listed = listOf(job(film, HomeJobState.DOWNLOADING))
        home.refresh("running")
        home.start(playable(film), DownloadChoice.Sound)
        runCurrent()

        home.cancelRunning(listOf(film), "a test")
        runCurrent()
        phone.forgetCancelled(listOf(film))
        disk.complete(Unit)
        runCurrent()

        assertEquals(listOf(film.value), api.cancelled)
    }

    @Test
    fun `a cancel right after a new wish is newer than it, though the wish is not sent yet`() = runTest(dispatcher) {
        val home = home(backgroundScope)
        api.listed = listOf(job(film, HomeJobState.DOWNLOADING))
        home.refresh("running")

        home.start(playable(film), DownloadChoice.Sound)
        home.cancelRunning(listOf(film), "a test")
        runCurrent()

        assertEquals(listOf(film.value), api.cancelled)
        assertEquals("and it is remembered", setOf(film), local.cancelledByUser.value)
    }

    @Test
    fun `cancelling a running home download from the strip is remembered like any other cancel`() =
        runTest(dispatcher) {
            val operations = Operations()
            val home = HomeDownloads(
                api,
                PhoneSide({ tokens }, { emptyList() }, { false }),
                local,
                operations,
                Notices(),
                backgroundScope,
                Pacing(pollMs = 1_000, idleMs = 600_000),
            )
            api.listed = listOf(job(film, HomeJobState.DOWNLOADING))
            home.refresh("running")
            advanceTimeBy(100)
            runCurrent()
            operations.cancel(operations.running.value.single().id)
            advanceTimeBy(100)
            runCurrent()

            assertEquals(listOf(film.value), api.cancelled)
            assertEquals(setOf(film), local.cancelledByUser.value)
        }
}
