package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.InMemoryLastHeard
import com.dewijones92.totum.data.home.LastHeardJobs
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnUnreachablePiIsSaidTest {

    private class Notices : HomeNotices {
        val undone = mutableListOf<Triple<HomeAct, List<String>, String?>>()
        override fun started(title: String) = Unit
        override fun ready(title: String) = Unit
        override fun refused(title: String, why: String) = Unit
        override fun problem(key: String, text: String) = Unit
        override fun notDone(act: HomeAct, titles: List<String>, refusal: String?) {
            undone += Triple(act, titles, refusal)
        }
    }

    private val api = FakeHomeApi()
    private val notices = Notices()
    private val phone = FakeDownloadManager()
    private val saved = InMemoryLastHeard()

    private fun video(id: String) = PlayableItem(
        MediaItem(MediaItemId(id), SourceId("s"), "Film $id", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=$id")),
    )

    private fun job(id: String, state: HomeJobState = HomeJobState.DONE) =
        HomeJob(id, video(id).toBackup(), state, audioOnly = false, bytes = 5, totalBytes = 10)

    private fun TestScope.home() = HomeDownloads(
        api,
        PhoneSide({ null }, { emptyList() }, { false }),
        phone,
        Operations(),
        notices,
        backgroundScope,
        Pacing(pollMs = 1_000, idleMs = 600_000),
        HomeMemory(saved, clock = { 1_000 }),
    )

    private fun onThePhone(id: String) = phone.place(DownloadedMedia(video(id), "/phone/$id.mkv", audioOnly = false))

    @Test
    fun `a delete while the Pi is away says its copy is still there, and nothing is deleted later`() = runTest {
        api.listed = listOf(job("a"), job("b"))
        val home = home()
        home.refresh("test")
        onThePhone("a")
        onThePhone("b")
        api.away = true

        val downloads = DeletesAtHomeToo(phone) { home }
        downloads.delete(MediaItemId("a"))
        runCurrent()
        downloads.delete(MediaItemId("b"))
        runCurrent()

        assertEquals(
            listOf(
                Triple(HomeAct.DELETE, listOf("Film a"), null),
                Triple(HomeAct.DELETE, listOf("Film a", "Film b"), null),
            ),
            notices.undone,
        )

        api.away = false
        home.refresh("back")
        runCurrent()
        assertEquals("a held delete could take a file fetched again since", emptyList<String>(), api.cancelled)
    }

    @Test
    fun `a delete straight after a start knows of the copy from the list as last heard`() = runTest {
        saved.save(LastHeardJobs(1_000, listOf(job("a"))))
        api.away = true
        val home = home()
        home.showLastHeard()
        onThePhone("a")

        DeletesAtHomeToo(phone) { home }.delete(MediaItemId("a"))
        runCurrent()

        assertEquals(listOf(Triple(HomeAct.DELETE, listOf("Film a"), null)), notices.undone)
    }

    @Test
    fun `a delete straight after a start asks the Pi first and then reaches it`() = runTest {
        saved.save(LastHeardJobs(1_000, listOf(job("a"))))
        api.listed = listOf(job("a"))
        val home = home()
        home.showLastHeard()
        onThePhone("a")

        DeletesAtHomeToo(phone) { home }.delete(MediaItemId("a"))
        runCurrent()

        assertEquals(listOf("a"), api.cancelled)
        assertEquals(emptyList<Any>(), notices.undone)
    }

    @Test
    fun `a delete of a copy the Pi has forgotten since asks nothing of it and says nothing`() = runTest {
        api.listed = listOf(job("older"), job("newer"))
        val home = home()
        home.refresh("test")
        onThePhone("older")
        api.listed = listOf(job("newer"))
        home.refresh("the older one was forgotten")

        DeletesAtHomeToo(phone) { home }.delete(MediaItemId("older"))
        runCurrent()

        assertEquals(emptyList<String>(), api.cancelled)
        assertEquals(emptyList<Any>(), notices.undone)
    }

    @Test
    fun `a cancel from an old list never deletes a download that has finished since`() = runTest {
        saved.save(LastHeardJobs(1_000, listOf(job("a", HomeJobState.DOWNLOADING))))
        api.listed = listOf(job("a", HomeJobState.DONE))
        val home = home()
        home.showLastHeard()

        home.cancelRunning(listOf(MediaItemId("a")), "a test")
        runCurrent()

        assertEquals(emptyList<String>(), api.cancelled)
        assertEquals(emptyList<Any>(), notices.undone)
    }

    @Test
    fun `a cancel and a retry while the Pi is away say so too`() = runTest {
        api.listed = listOf(job("a", HomeJobState.DOWNLOADING), job("b", HomeJobState.FAILED))
        val home = home()
        home.refresh("test")
        api.away = true

        home.cancelRunning(listOf(MediaItemId("a")), "a test")
        runCurrent()
        home.retry(MediaItemId("b"))
        runCurrent()

        assertEquals(
            listOf(
                Triple(HomeAct.CANCEL, listOf("Film a"), null),
                Triple(HomeAct.RETRY, listOf("Film b"), null),
            ),
            notices.undone,
        )
    }

    @Test
    fun `a group tried again asks for each file, and reads the list once afterwards`() = runTest {
        api.listed = listOf(job("a", HomeJobState.FAILED), job("b", HomeJobState.FAILED), job("c"))
        val home = home()
        home.refresh("test")
        val readsBefore = api.jobsAsked

        home.retryMany(listOf(MediaItemId("a"), MediaItemId("b")))
        runCurrent()

        assertEquals(listOf("a", "b"), api.retryAsked)
        assertEquals("a group is no yes to a film", listOf(true, true), api.retriedAsOneOfMany)
        assertEquals(readsBefore + 1, api.jobsAsked)
        assertEquals(emptyList<Any>(), notices.undone)
    }

    @Test
    fun `a group tried again while the Pi is away asks once and names every file in one notice`() = runTest {
        api.listed = listOf(job("a", HomeJobState.FAILED), job("b", HomeJobState.FAILED))
        val home = home()
        home.refresh("test")
        api.away = true

        home.retryMany(listOf(MediaItemId("a"), MediaItemId("b")))
        runCurrent()

        assertEquals(listOf("a"), api.retryAsked)
        assertEquals(listOf(Triple(HomeAct.RETRY, listOf("Film a", "Film b"), null)), notices.undone)
    }
}
