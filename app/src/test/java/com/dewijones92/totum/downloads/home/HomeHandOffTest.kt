package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.RetryPlan
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.InMemoryOutbox
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.cause
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.ui.library.LibraryViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeHandOffTest {

    private val id = MediaItemId("abcdefghijk")
    private val video = PlayableItem(
        MediaItem(id, SourceId("s"), "A film", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")),
    )
    private val api = FakeHomeApi()
    private val phone = FakeDownloadManager()
    private val handedOff = InMemoryKeptAtHome()
    private val kept = InMemoryKeptAtHome()
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)

    private fun home(scope: CoroutineScope) = HomeDownloads(
        api,
        PhoneSide(
            { tokens },
            { listOf(PhoneDecoder("avc", 1080, true)) },
            { false },
            kept = kept,
            handedOff = handedOff,
        ),
        phone,
        Operations(),
        NoHomeNotices,
        scope,
        Pacing(pollMs = 1),
        HomeMemory(outbox = InMemoryOutbox()),
    )

    private fun piHas(state: HomeJobState) {
        api.listed = listOf(HomeJob(id.value, video.toBackup(), state, false, bytes = 0, totalBytes = 10))
    }

    private fun failOnPhone(reason: String) {
        phone.know(video)
        phone.setFailed(id, reason)
    }

    private suspend fun records() = phone.observeRecords().first()

    private suspend fun TestScope.handOff(home: HomeDownloads) {
        home.handOff(video, DownloadChoice.Video(720), "no space left on device")
        runCurrent()
    }

    @Test
    fun `a hand-off asks home for the same job a send makes, and the phone's failed row goes once home has it`() =
        runTest {
            val home = home(backgroundScope)
            failOnPhone("no space left on device")

            handOff(home)
            assertEquals(listOf(id.value), api.piJobs.keys.toList())
            assertEquals("the failed row stays until home lists the job", 1, records().size)

            piHas(HomeJobState.WAITING)
            home.refresh("the Pi answered")
            runCurrent()

            assertTrue("the phone's failed row is removed", records().isEmpty())
            assertTrue("and the file is not copied back by itself", id.value in kept.ids.value)
            assertTrue("the hand-off is settled", handedOff.ids.value.isEmpty())
        }

    @Test
    fun `a hand-off made while home is away waits in the outbox and the failed row stays until home has it`() =
        runTest {
            val home = home(backgroundScope)
            failOnPhone("no space left on device")
            api.away = true

            handOff(home)

            assertEquals(listOf(id.value), home.waiting.value.map { it.key })
            assertTrue(api.piJobs.isEmpty())
            assertEquals(1, records().size)
            assertTrue(id.value in handedOff.ids.value)

            api.away = false
            home.refresh("home is back")
            piHas(HomeJobState.WAITING)
            home.refresh("and listed")
            runCurrent()

            assertEquals(listOf(id.value), api.piJobs.keys.toList())
            assertTrue(records().isEmpty())
            assertTrue(handedOff.ids.value.isEmpty())
        }

    @Test
    fun `a refused hand-off leaves the phone's row exactly as it was`() = runTest {
        val home = home(backgroundScope)
        failOnPhone("no space left on device")
        api.refuse = "the Pi is full"

        handOff(home)
        piHas(HomeJobState.WAITING)
        home.refresh("listed anyway")
        runCurrent()

        assertTrue(handedOff.ids.value.isEmpty())
        assertEquals(1, records().size)
        assertFalse(id.value in kept.ids.value)
    }

    @Test
    fun `a copy that finished on the phone meanwhile is never deleted`() = runTest {
        val home = home(backgroundScope)
        failOnPhone("no space left on device")
        handOff(home)
        phone.place(DownloadedMedia(video, "/data/a.mp4", false))

        piHas(HomeJobState.WAITING)
        home.refresh("listed")
        runCurrent()

        assertEquals(1, phone.observeDownloaded().first().size)
        assertTrue(handedOff.ids.value.isEmpty())
    }

    @Test
    fun `withdrawing a held hand-off releases its record, so a job listed later is not settled`() =
        runTest {
            val home = home(backgroundScope)
            failOnPhone("no space left on device")
            api.away = true
            handOff(home)
            assertTrue(id.value in handedOff.ids.value)

            home.withdraw(id.value)
            runCurrent()

            assertTrue("the outbox entry is gone", home.waiting.value.isEmpty())
            assertTrue("and so is the hand-off record: ${handedOff.ids.value}", handedOff.ids.value.isEmpty())

            api.away = false
            piHas(HomeJobState.WAITING)
            home.refresh("a job of the same id appears")
            runCurrent()

            assertEquals("the phone's row is not removed for a hand-off that was withdrawn", 1, records().size)
        }

    @Test
    fun `a hand-off whose job home has not listed yet says so once, not on every read`() = runTest {
        val logged = mutableListOf<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
        try {
            val home = home(backgroundScope)
            failOnPhone("no space left on device")
            handOff(home)

            repeat(3) {
                home.refresh("read $it")
                runCurrent()
            }

            val notYet = logged.filter { "is not a job at home yet" in it }
            assertEquals(notYet.toString(), 1, notYet.size)

            piHas(HomeJobState.WAITING)
            home.refresh("listed")
            runCurrent()
            assertTrue(logged.any { "hand-off settled" in it })
        } finally {
            Diag.sink = Diag.Sink { _, _, _, _ -> }
        }
    }

    @Test
    fun `the settled line says where the file is for the state of the job, and a failed job has no file at home`() {
        assertEquals("the file is at home", whereTheFileIs(HomeJobState.DONE))
        assertEquals("home is still fetching it, so the file will be at home", whereTheFileIs(HomeJobState.DOWNLOADING))
        assertEquals("home is still fetching it, so the file will be at home", whereTheFileIs(HomeJobState.WAITING))
        assertEquals("home failed to fetch it, so there is no file at home", whereTheFileIs(HomeJobState.FAILED))
    }

    private fun failed(reason: String, retry: RetryPlan? = null) =
        LibraryViewModel.Failed(
            video.item,
            reason,
            retry,
            DownloadState.Failed(reason).cause,
            video,
        )

    @Test
    fun `the offer is made for every cause but a permanent one, and never for a retry that is still going`() {
        assertTrue(failed("no space left on device").canGoHome)
        assertTrue(failed("HTTP Error 403: Forbidden").canGoHome)
        assertTrue(failed("something odd happened").canGoHome)
        assertFalse(failed("Join this channel to get access to members-only content").canGoHome)
        assertFalse(failed("Sign in to confirm your age").canGoHome)
        assertFalse(failed("no space left on device", RetryPlan(1, 3, 0)).canGoHome)
        assertFalse(LibraryViewModel.Failed(video.item, "no space left on device").canGoHome)
    }
}
