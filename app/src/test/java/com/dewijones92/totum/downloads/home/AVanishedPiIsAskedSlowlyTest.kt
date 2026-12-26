package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AVanishedPiIsAskedSlowlyTest {

    private val api = FakeHomeApi()
    private var online = true
    private val networkChanges = MutableSharedFlow<Boolean>()
    private val film = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A film", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")),
    )

    private val downloading =
        HomeJob("abcdefghijk", film.toBackup(), HomeJobState.DOWNLOADING, false, bytes = 5, totalBytes = 10)

    private fun TestScope.watchingABusyPi(): HomeDownloads {
        api.listed = listOf(downloading)
        val home = watching()
        advanceTimeBy(10 * POLL + 1)
        assertTrue("a busy Pi is followed closely: ${api.jobsAsked}", api.jobsAsked >= 10)
        return home
    }

    private fun TestScope.watching(): HomeDownloads {
        val home = HomeDownloads(
            api,
            PhoneSide({ null }, { emptyList() }, { false }, online = { online }),
            FakeDownloadManager(),
            Operations(),
            NoHomeNotices,
            backgroundScope,
            Pacing(pollMs = POLL, idleMs = IDLE, refreshWhen = networkChanges, outboxMs = SLOW),
        )
        home.watch()
        runCurrent()
        return home
    }

    private fun TestScope.asksIn(ms: Long): Int {
        val before = api.jobsAsked
        advanceTimeBy(ms)
        return api.jobsAsked - before
    }

    @Test
    fun `a Pi that stops answering with a job running is asked slowly, not every two seconds`() = runTest {
        watchingABusyPi()
        api.away = true
        asksIn(3 * POLL)

        assertEquals("one an outbox interval", 10, asksIn(10 * SLOW))
    }

    @Test
    fun `an error from the proxy counts the same as no answer`() = runTest {
        watchingABusyPi()
        api.jobsRefusal = HomeAnswer.No("HTTP 502", httpCode = 502)
        asksIn(3 * POLL)

        assertEquals(10, asksIn(10 * SLOW))
    }

    @Test
    fun `one missed answer does not slow it down`() = runTest {
        watchingABusyPi()
        api.away = true
        asksIn(POLL)
        api.away = false

        assertEquals(20, asksIn(20 * POLL))
    }

    @Test
    fun `a Pi that answers again is followed closely again`() = runTest {
        watchingABusyPi()
        api.away = true
        asksIn(3 * POLL + 3 * SLOW)
        api.away = false
        asksIn(SLOW)

        assertEquals(20, asksIn(20 * POLL))
    }

    @Test
    fun `an answer heard by another caller wakes the slow loop`() = runTest {
        val home = watchingABusyPi()
        api.away = true
        asksIn(3 * POLL + 1)
        api.away = false

        home.refresh("the Library was opened")
        runCurrent()

        assertEquals("not left asleep for the rest of the slow pause", 5, asksIn(5 * POLL + 1))
    }

    @Test
    fun `offline it is hardly asked at all, and the network coming back wakes it`() = runTest {
        watchingABusyPi()
        api.away = true
        online = false
        asksIn(3 * POLL)

        assertEquals("nothing is asked while there is no network", 0, asksIn(IDLE / 2))

        online = true
        api.away = false
        networkChanges.emit(true)
        runCurrent()

        assertEquals("and it is followed closely at once", 20, asksIn(20 * POLL + 1))
    }

    @Test
    fun `a film the Pi took shows within half a minute, though its list could not be read just then`() = runTest {
        val home = watching()
        api.jobsRefusal = HomeAnswer.No("HTTP 502", httpCode = 502)
        assertEquals(Started.Accepted("abcdefghijk"), home.startNow(film, choice = null))
        asksIn(3 * SLOW)
        api.jobsRefusal = null
        api.listed = listOf(downloading)

        asksIn(SLOW + 1)

        assertTrue("the film is not shown: ${home.jobs.value}", film.item.id in home.jobs.value)
    }

    @Test
    fun `a film that waited for the Pi shows within half a minute after the Pi took it, too`() = runTest {
        val home = watching()
        api.away = true
        assertTrue(home.startNow(film, choice = null) is Started.Held)
        api.away = false
        api.jobsRefusalAfterAStart = HomeAnswer.No("HTTP 502", httpCode = 502)
        asksIn(3 * SLOW)
        assertEquals("the Pi took it", listOf("abcdefghijk"), api.piJobs.keys.toList())
        api.jobsRefusalAfterAStart = null
        api.jobsRefusal = null
        api.listed = listOf(downloading)

        asksIn(SLOW + 1)

        assertTrue("the film is not shown: ${home.jobs.value}", film.item.id in home.jobs.value)
    }

    @Test
    fun `once the list was read after a send, a Pi with nothing to do is left in peace again`() = runTest {
        val home = watching()
        api.jobsRefusal = HomeAnswer.No("HTTP 502", httpCode = 502)
        home.startNow(film, choice = null)
        asksIn(3 * SLOW)
        api.jobsRefusal = null
        asksIn(SLOW + 1)

        assertEquals(0, asksIn(IDLE / 2))
    }

    private companion object {
        const val POLL = 2_000L
        const val SLOW = 30_000L
        const val IDLE = 600_000L
    }
}
