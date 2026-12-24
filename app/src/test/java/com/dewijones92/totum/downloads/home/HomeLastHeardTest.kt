package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeHeard
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.InMemoryLastHeard
import com.dewijones92.totum.data.home.LastHeardJobs
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.data.home.PiKnowledge
import com.dewijones92.totum.domain.CopyForm
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PiSays
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLastHeardTest {

    private val video = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A film", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")),
    )
    private val api = FakeHomeApi()
    private val store = InMemoryLastHeard()
    private var now = 1_000_000L
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)

    private fun job(state: HomeJobState, bytes: Long = 5) =
        HomeJob("abcdefghijk", video.toBackup(), state, false, bytes = bytes, totalBytes = 10)

    private fun home(scope: CoroutineScope, saved: InMemoryLastHeard = store) = HomeDownloads(
        api,
        PhoneSide({ tokens }, { listOf(PhoneDecoder("avc", 1080, true)) }, { false }),
        FakeDownloadManager(),
        Operations(),
        NoHomeNotices,
        scope,
        Pacing(pollMs = 1),
        HomeMemory(saved, clock = { now }),
    )

    @Test
    fun `a good read is live now and is saved with its time`() = runTest {
        val home = home(backgroundScope)
        api.listed = listOf(job(HomeJobState.DOWNLOADING))

        home.refresh("test")

        assertEquals(HomeHeard.Live(now), home.heard.value)
        assertTrue(home.view.value.jobs.single().state == HomeJobState.DOWNLOADING)
        assertEquals(now, store.load()?.atEpochMs)
        assertEquals(1, store.load()?.jobs?.size)
    }

    @Test
    fun `when home stops answering the rows stay but are last heard, at the time of the last good read`() = runTest {
        val home = home(backgroundScope)
        api.listed = listOf(job(HomeJobState.DOWNLOADING))
        home.refresh("test")
        val heardAt = now

        now += 5 * 60_000
        api.away = true
        home.refresh("later")

        assertEquals(HomeHeard.LastHeard(heardAt, fromDisk = false), home.heard.value)
        assertTrue("stale, not live", home.view.value.stale)
        assertEquals(listOf(HomeJobState.DOWNLOADING), home.view.value.jobs.map { it.state })
    }

    @Test
    fun `when home answers again the rows are live again and say what home says now`() = runTest {
        val home = home(backgroundScope)
        api.listed = listOf(job(HomeJobState.DOWNLOADING))
        home.refresh("test")
        api.away = true
        home.refresh("away")

        api.away = false
        api.listed = listOf(job(HomeJobState.DONE))
        now += 1_000
        home.refresh("back")

        assertEquals(HomeHeard.Live(now), home.heard.value)
        assertEquals(listOf(HomeJobState.DONE), home.view.value.jobs.map { it.state })
    }

    @Test
    fun `after a restart with home out of reach the saved list shows as last heard, never as live`() = runTest {
        store.save(LastHeardJobs(1_000, listOf(job(HomeJobState.DOWNLOADING), job(HomeJobState.DONE).copy(id = "b"))))
        api.away = true
        val home = home(backgroundScope)

        home.showLastHeard()
        assertEquals("still being asked", PiSays.Asking, home.knowledge.value.about(video.item.id))
        home.refresh("launch")

        assertEquals(HomeHeard.LastHeard(1_000, fromDisk = true), home.heard.value)
        assertEquals(2, home.view.value.jobs.size)
        assertNull("nothing treats the saved list as a read", home.jobsRead.value)
        assertNull(home.rowsRead.value)
        assertNull("a saved finished job is not offered as playable from home", home.atHome(video))
        assertTrue(home.jobs.value.isEmpty())
        val remembered = home.knowledge.value
        assertEquals(PiSays.HasIt(CopyForm.VIDEO, bytes = 5), remembered.about(MediaItemId("b")))
        assertEquals("it may have ended since", PiSays.NotHeard, remembered.about(video.item.id))
    }

    @Test
    fun `a saved list never replaces one home has already given this session`() = runTest {
        store.save(LastHeardJobs(1_000, listOf(job(HomeJobState.DOWNLOADING))))
        val home = home(backgroundScope)
        api.listed = listOf(job(HomeJobState.DONE))
        home.refresh("first")

        home.showLastHeard()

        assertEquals(PiSays.HasIt(CopyForm.VIDEO, bytes = 5), home.knowledge.value.about(video.item.id))
        assertEquals(HomeHeard.Live(now), home.heard.value)
        assertEquals(listOf(HomeJobState.DONE), home.view.value.jobs.map { it.state })
    }

    @Test
    fun `nothing saved and nothing heard shows nothing and claims nothing`() = runTest {
        api.away = true
        val home = home(backgroundScope)

        home.showLastHeard()
        assertEquals("no claim before the first answer", PiKnowledge.Asking, home.knowledge.value)
        home.refresh("launch")

        assertEquals(HomeHeard.Never, home.heard.value)
        assertTrue(home.view.value.jobs.isEmpty())
        assertEquals(PiKnowledge.NotHeard, home.knowledge.value)
    }

    @Test
    fun `a Pi that fails before the saved list is read waits for that list`() = runTest {
        api.away = true
        val empty = home(backgroundScope)
        empty.refresh("launch")
        assertEquals(PiKnowledge.Asking, empty.knowledge.value)
        empty.showLastHeard()
        assertEquals(PiKnowledge.NotHeard, empty.knowledge.value)

        store.save(LastHeardJobs(1_000, listOf(job(HomeJobState.DOWNLOADING))))
        val saved = home(backgroundScope)
        saved.refresh("launch")
        saved.showLastHeard()
        assertEquals(PiSays.NotHeard, saved.knowledge.value.about(video.item.id))
    }

    @Test
    fun `with no home server there is no Pi to be unsure about`() = runTest {
        val home = HomeDownloads(
            null,
            PhoneSide({ tokens }, { emptyList() }, { false }),
            FakeDownloadManager(),
            Operations(),
            NoHomeNotices,
            backgroundScope,
        )

        assertEquals(PiKnowledge.NoPi, home.knowledge.value)
    }

    @Test
    fun `progress alone is saved at most once a minute, and the newest is saved when home goes quiet`() = runTest {
        val home = home(backgroundScope)
        api.listed = listOf(job(HomeJobState.DOWNLOADING, bytes = 1))
        home.refresh("one")
        val firstSave = store.load()

        now += 2_000
        api.listed = listOf(job(HomeJobState.DOWNLOADING, bytes = 4))
        home.refresh("two")
        assertEquals("only progress moved, inside a minute: not saved again", firstSave, store.load())

        now += 2_000
        api.listed = listOf(job(HomeJobState.DOWNLOADING, bytes = 8))
        home.refresh("three")
        api.away = true
        home.refresh("gone")

        assertEquals("the newest read is saved when home stops answering", now, store.load()?.atEpochMs)
        assertEquals(8L, store.load()?.jobs?.single()?.bytes)
    }
}
