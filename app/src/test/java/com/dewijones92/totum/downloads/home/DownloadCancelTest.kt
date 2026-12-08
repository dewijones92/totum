package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.downloads.CancelScope
import com.dewijones92.totum.downloads.DownloadCancel
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadCancelTest {

    private class Notices : HomeNotices {
        override fun started(title: String) = Unit
        override fun ready(title: String) = Unit
        override fun refused(title: String, why: String) = Unit
        override fun problem(key: String, text: String) = Unit
        override fun noRoomOnPhone(title: String, needsBytes: Long, hasBytes: Long) = Unit
    }

    private val api = FakeHomeApi()
    private val local = FakeDownloadManager()
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)

    private fun item(id: String) = MediaItem(
        MediaItemId(id),
        SourceId("torrent"),
        "File $id",
        publishedAt = null,
        duration = null
    )

    private fun job(id: String, state: HomeJobState) =
        HomeJob(
            id,
            PlayableItem(item(id), PlayHandle.Podcast()).toBackup(),
            state,
            audioOnly = false,
            bytes = 1,
            totalBytes = 10
        )

    private fun kotlinx.coroutines.test.TestScope.cancelling(): Pair<DownloadCancel, HomeDownloads> {
        val home = HomeDownloads(
            api,
            PhoneSide({ tokens }, { listOf(PhoneDecoder("avc", 1080, true)) }, { false }, copyOnWifi = { true }),
            local,
            Operations(),
            Notices(),
            backgroundScope,
            Pacing(pollMs = 1_000, idleMs = 600_000),
        )
        return DownloadCancel(local, home, backgroundScope) to home
    }

    @Test
    fun `cancelling a group stops its phone downloads and its running Pi jobs and nothing else`() = runTest {
        local.know(PlayableItem(item("torrent:aaa:1"), PlayHandle.Podcast()))
        local.setDownloading(MediaItemId("torrent:aaa:1"), 1, 100)
        api.listed = listOf(
            job("torrent:aaa:2", HomeJobState.DOWNLOADING),
            job("torrent:aaa:3", HomeJobState.WAITING),
            job("torrent:bbb:1", HomeJobState.DOWNLOADING),
        )
        val (cancel, home) = cancelling()
        home.refresh("test")

        cancel.cancel(
            listOf("torrent:aaa:1", "torrent:aaa:2", "torrent:aaa:3").map { MediaItemId(it) },
            "a test",
        )
        runCurrent()

        assertEquals(
            "the phone manager is asked about each id in the group only",
            setOf("torrent:aaa:1", "torrent:aaa:2", "torrent:aaa:3").map { MediaItemId(it) }.toSet(),
            local.cancelled.toSet(),
        )
        assertEquals(setOf("torrent:aaa:2", "torrent:aaa:3"), api.cancelled.toSet())
    }

    @Test
    fun `cancelling never deletes a finished copy at home`() = runTest {
        api.listed = listOf(job("torrent:aaa:1", HomeJobState.DONE))
        val (cancel, home) = cancelling()
        home.refresh("test")

        cancel.cancel(MediaItemId("torrent:aaa:1"), "a test")
        runCurrent()

        assertTrue("a DONE job is not cancelled: ${api.cancelled}", api.cancelled.isEmpty())
    }

    @Test
    fun `a cancel that stops a running Pi job is remembered, one that finds only a finished copy is not`() = runTest {
        api.listed = listOf(
            job("torrent:aaa:1", HomeJobState.DOWNLOADING),
            job("torrent:aaa:2", HomeJobState.WAITING),
            job("torrent:aaa:3", HomeJobState.DONE),
        )
        val (cancel, home) = cancelling()
        home.refresh("test")

        cancel.cancel(listOf("torrent:aaa:1", "torrent:aaa:2", "torrent:aaa:3").map { MediaItemId(it) }, "a test")
        runCurrent()

        assertEquals(
            setOf("torrent:aaa:1", "torrent:aaa:2").map { MediaItemId(it) }.toSet(),
            local.cancelledByUser.value,
        )
    }

    @Test
    fun `a notification's Cancel all stops what runs on the phone and leaves the Pi's own jobs running`() = runTest {
        listOf("a", "b").forEach {
            local.know(PlayableItem(item(it), PlayHandle.Podcast()))
            local.setDownloading(MediaItemId(it), 1, 100)
        }
        api.listed = listOf(job("torrent:aaa:1", HomeJobState.DOWNLOADING), job("torrent:aaa:2", HomeJobState.WAITING))
        val (cancel, home) = cancelling()
        home.refresh("test")

        cancel.cancelEverything("a test", CancelScope.PHONE_ONLY)
        runCurrent()

        assertEquals(setOf("a", "b").map { MediaItemId(it) }.toSet(), local.cancelled.toSet())
        assertTrue("the Pi's jobs are untouched: ${api.cancelled}", api.cancelled.isEmpty())
        assertEquals(setOf("a", "b").map { MediaItemId(it) }.toSet(), local.cancelledByUser.value)
    }

    @Test
    fun `the Downloads page's Cancel all still stops the Pi's running jobs too`() = runTest {
        local.know(PlayableItem(item("a"), PlayHandle.Podcast()))
        local.setDownloading(MediaItemId("a"), 1, 100)
        api.listed = listOf(job("torrent:aaa:1", HomeJobState.DOWNLOADING))
        val (cancel, home) = cancelling()
        home.refresh("test")

        cancel.cancelEverything("a test", CancelScope.EVERYTHING)
        runCurrent()

        assertEquals(listOf("torrent:aaa:1"), api.cancelled)
        assertEquals(setOf("a", "torrent:aaa:1").map { MediaItemId(it) }.toSet(), local.cancelledByUser.value)
    }

    @Test
    fun `cancel everything takes a snapshot of what was running when it was tapped`() = runTest {
        listOf("a", "b", "c").forEach {
            local.know(PlayableItem(item(it), PlayHandle.Podcast()))
            local.setDownloading(MediaItemId(it), 1, 100)
        }
        api.listed = listOf(job("torrent:aaa:1", HomeJobState.DOWNLOADING), job("torrent:aaa:2", HomeJobState.DONE))
        val (cancel, home) = cancelling()
        home.refresh("test")

        cancel.cancelEverything("a test")
        runCurrent()

        assertEquals(
            setOf("a", "b", "c", "torrent:aaa:1").map { MediaItemId(it) }.toSet(),
            local.cancelled.toSet(),
        )
        assertEquals(listOf("torrent:aaa:1"), api.cancelled)
    }
}
