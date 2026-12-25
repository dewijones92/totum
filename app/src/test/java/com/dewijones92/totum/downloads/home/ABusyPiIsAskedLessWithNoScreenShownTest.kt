package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ABusyPiIsAskedLessWithNoScreenShownTest {

    private val api = FakeHomeApi()
    private val screenShown = MutableStateFlow(true)
    private val film = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A film", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")),
    )

    private fun job(state: HomeJobState) =
        HomeJob("abcdefghijk", film.toBackup(), state, false, bytes = 5, totalBytes = 10)

    private fun TestScope.watching(): HomeDownloads {
        api.listed = listOf(job(HomeJobState.DOWNLOADING))
        val home = HomeDownloads(
            api,
            PhoneSide({ null }, { emptyList() }, { false }, online = { true }),
            FakeDownloadManager(),
            Operations(),
            NoHomeNotices,
            backgroundScope,
            Pacing(pollMs = POLL, idleMs = IDLE, screenShown = screenShown, offScreenMs = OFF_SCREEN),
        )
        home.watch()
        runCurrent()
        return home
    }

    private fun TestScope.asksIn(ms: Long): Int {
        val before = api.jobsAsked
        advanceTimeBy(ms)
        runCurrent()
        return api.jobsAsked - before
    }

    @Test
    fun `it is followed closely while the app is on screen and slower while it is not`() = runTest {
        watching()
        assertEquals(15, asksIn(15 * POLL))

        screenShown.value = false
        asksIn(POLL)

        assertEquals(10, asksIn(10 * OFF_SCREEN))
    }

    @Test
    fun `opening the app again asks at once`() = runTest {
        watching()
        screenShown.value = false
        asksIn(POLL + OFF_SCREEN + 1)

        screenShown.value = true

        assertEquals("the list on screen could be 15 s old", 1, asksIn(1))
        assertEquals(10, asksIn(10 * POLL))
    }

    @Test
    fun `a download that finishes with the app closed is heard of within one slow turn`() = runTest {
        val home = watching()
        screenShown.value = false
        asksIn(POLL)

        api.listed = listOf(job(HomeJobState.DONE))
        asksIn(OFF_SCREEN + 1)

        assertEquals(listOf(HomeJobState.DONE), home.jobs.value.values.map { it.state })
    }

    private companion object {
        const val POLL = 2_000L
        const val OFF_SCREEN = 15_000L
        const val IDLE = 600_000L
    }
}
