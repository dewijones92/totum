package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.backup.toPlayable
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.data.download.FailedUpgrade
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeProblem
import com.dewijones92.totum.data.home.HomeSeverity
import com.dewijones92.totum.data.home.PhoneDecoder
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StoppedAt
import com.dewijones92.totum.domain.StorageUsage
import com.dewijones92.totum.domain.pictureStopped
import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.DownloadChoice
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HomeDownloadsTest {

    private val watch = HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")
    private val video = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A film", publishedAt = null, duration = null),
        PlayHandle.Video(watch),
    )

    private class Notices : HomeNotices {
        val said = mutableListOf<String>()
        override fun started(title: String) { said += "started $title" }
        override fun ready(title: String) { said += "ready $title" }
        override fun refused(title: String, why: String) { said += "refused $title: $why" }
        override fun problem(key: String, text: String) { said += "problem $text" }
        override fun noRoomOnPhone(title: String, needsBytes: Long, hasBytes: Long) {
            said += "no room $title needs $needsBytes has $hasBytes"
        }
    }

    private val api = FakeHomeApi()
    private val notices = Notices()
    private val local = FakeDownloadManager()
    private var unmetered = false
    private val tokens = OAuthTokens(AccessToken("a"), RefreshToken("r"), 9)

    private fun home(scope: kotlinx.coroutines.CoroutineScope) = HomeDownloads(
        api,
        PhoneSide({ tokens }, { listOf(PhoneDecoder("avc", 1080, true)) }, { unmetered }, copyOnWifi = { true }),
        local,
        Operations(),
        notices,
        scope,
        Pacing(pollMs = 1),
    )

    private fun job(state: HomeJobState, audioOnly: Boolean = false) =
        HomeJob("abcdefghijk", video.toBackup(), state, audioOnly, bytes = 5, totalBytes = 10)

    @Test
    fun `a video sent home hands over the sign-in once, with the phone's decoders and the chosen height`() = runTest {
        val home = home(this)
        home.start(video, DownloadChoice.Video(720))
        home.start(video, DownloadChoice.Sound)
        advanceUntilIdle()
        assertEquals(1, api.handedOver.size)
        assertEquals("r", api.handedOver.single().refreshToken)
        assertEquals(720, api.started[0].maxHeight)
        assertEquals(listOf(PhoneDecoder("avc", 1080, true)), api.started[0].decoders)
        assertTrue(api.started[1].audioOnly)
        assertEquals(listOf("started A film", "started A film"), notices.said)
    }

    @Test
    fun `a refusal is told, not swallowed`() = runTest {
        api.refuse = "❌ Not enough space on the Pi (12 GB free)"
        home(this).start(video, null)
        advanceUntilIdle()
        assertEquals(listOf("refused A film: ❌ Not enough space on the Pi (12 GB free)"), notices.said)
    }

    @Test
    fun `a finished copy is offered to play, and copied only on an unmetered network`() = runTest {
        val home = home(this)
        api.listed = listOf(job(HomeJobState.DOWNLOADING))
        home.refresh("test")
        assertNull(home.atHome(video))
        api.listed = listOf(job(HomeJobState.DONE))
        home.refresh("test")
        assertEquals(HomeCopy(HttpUrl.of("https://home.test/fetch/files/abcdefghijk"), false), home.atHome(video))
        api.listed = listOf(job(HomeJobState.DONE).copy(height = 2160))
        home.refresh("measured")
        assertEquals(2160, home.atHome(video)?.height)
        assertEquals(listOf("ready A film"), notices.said)
        assertTrue("nothing copied on mobile data", local.requested.isEmpty())
        unmetered = true
        home.refresh("on Wi-Fi")
        assertEquals(listOf(MediaItemId("abcdefghijk") to false), local.requested)
    }

    @Test
    fun `a job that was already done when the app started is not announced`() = runTest {
        api.listed = listOf(job(HomeJobState.DONE))
        home(this).refresh("launch")
        assertTrue(notices.said.isEmpty())
    }

    @Test
    fun `a video at home replaces a sound-only copy on the phone, never the other way round`() = runTest {
        unmetered = true
        local.place(com.dewijones92.totum.domain.DownloadedMedia(video, "/phone/a.m4a", audioOnly = true))
        api.listed = listOf(job(HomeJobState.DONE, audioOnly = false))
        home(this).refresh("video ready")
        assertEquals(listOf(MediaItemId("abcdefghijk") to false), local.requested)

        local.requested.clear()
        local.place(com.dewijones92.totum.domain.DownloadedMedia(video, "/phone/a.mkv", audioOnly = false))
        api.listed = listOf(job(HomeJobState.DONE, audioOnly = true))
        home(this).refresh("sound ready")
        assertTrue(local.requested.isEmpty())
    }

    @Test
    fun `after sending a job home it is followed closely, not at the idle pace`() = runTest {
        val home = HomeDownloads(
            api,
            PhoneSide({ tokens }, { emptyList() }, { false }),
            local,
            Operations(),
            notices,
            backgroundScope,
            Pacing(pollMs = 1_000, idleMs = 600_000),
        )
        home.watch()
        advanceTimeBy(5_000)
        api.listed = listOf(job(HomeJobState.DOWNLOADING))
        home.start(video, null)
        advanceTimeBy(500)
        api.listed = listOf(job(HomeJobState.DONE))
        advanceTimeBy(3_000)
        assertTrue(notices.said.toString(), "ready A film" in notices.said)
    }

    @Test
    fun `a move kept from before a restart is not dropped before home's jobs have been read`() = runTest {
        val moving = InMemoryKeptAtHome().also { it.keep("abcdefghijk") }
        local.setDownloading(video.item.id, 5, 10)
        api.listed = listOf(job(HomeJobState.DONE))
        val home = HomeDownloads(
            api,
            PhoneSide({ tokens }, { emptyList() }, { false }, { true }, movingToPhone = moving),
            local,
            Operations(),
            notices,
            backgroundScope,
            Pacing(pollMs = 1_000, idleMs = 600_000),
        )

        home.watch()
        runCurrent()

        assertTrue("the move was dropped at start-up: ${moving.ids.value}", "abcdefghijk" in moving.ids.value)
    }

    @Test
    fun `a move or a copy to a phone with too little room is refused before anything is fetched`() = runTest {
        val moving = InMemoryKeptAtHome()
        val home = HomeDownloads(
            api,
            PhoneSide(
                { tokens },
                { emptyList() },
                { false },
                { true },
                freeBytes = { 4 },
                movingToPhone = moving,
            ),
            local,
            Operations(),
            notices,
            this,
            Pacing(pollMs = 1),
        )
        api.listed = listOf(job(HomeJobState.DONE))
        home.refresh("done")

        home.moveToPhone(video.item.id)
        home.copyNow(video.item.id)
        advanceUntilIdle()

        assertTrue("nothing was fetched: ${local.requested}", local.requested.isEmpty())
        assertTrue("no move was begun", moving.ids.value.isEmpty())
        assertEquals(listOf("no room A film needs 10 has 4", "no room A film needs 10 has 4"), notices.said)
    }

    @Test
    fun `a phone with room, or one that cannot say, copies as before`() = runTest {
        var free: Long? = 10
        val home = HomeDownloads(
            api,
            PhoneSide({ tokens }, { emptyList() }, { false }, { true }, freeBytes = { free }),
            local,
            Operations(),
            notices,
            this,
            Pacing(pollMs = 1),
        )
        api.listed = listOf(job(HomeJobState.DONE))
        home.refresh("done")

        home.copyNow(video.item.id)
        free = null
        home.copyNow(video.item.id)
        advanceUntilIdle()

        assertEquals(2, local.requested.size)
    }

    @Test
    fun `cancelling a home download from the strip cancels it at home`() = runTest {
        val operations = Operations()
        val home = HomeDownloads(
            api,
            PhoneSide({ tokens }, { emptyList() }, { false }),
            local,
            operations,
            notices,
            backgroundScope,
            Pacing(pollMs = 1_000, idleMs = 600_000)
        )
        api.listed = listOf(job(HomeJobState.DOWNLOADING))
        home.refresh("running")
        advanceTimeBy(100)
        operations.cancel(operations.running.value.single().id)
        advanceTimeBy(100)
        assertEquals(listOf("abcdefghijk"), api.cancelled)
    }

    @Test
    fun `a phone copy moved home is deleted from the phone once home has it, a copy stays on both`() = runTest {
        val kept = InMemoryKeptAtHome()
        val moving = InMemoryKeptAtHome()
        val home = HomeDownloads(
            api,
            PhoneSide({ tokens }, { emptyList() }, { false }, { true }, kept, moving),
            local,
            Operations(),
            notices,
            this,
            Pacing(pollMs = 1),
        )
        local.place(DownloadedMedia(video, "/phone/a.mkv", audioOnly = true))
        home.sendFromPhone(video.item.id, move = true)
        advanceUntilIdle()
        assertTrue("the phone copy's variant is what goes home", api.started.single().audioOnly)
        api.listed = listOf(job(HomeJobState.DOWNLOADING, audioOnly = true))
        home.refresh("busy")
        assertEquals("still on the phone while home fetches", 1, local.observeDownloaded().first().size)
        api.listed = listOf(job(HomeJobState.DONE, audioOnly = true))
        home.refresh("done")
        advanceUntilIdle()
        assertTrue("deleted from the phone", local.observeDownloaded().first().isEmpty())
        assertTrue("kept at home, not copied back", "abcdefghijk" in kept.ids.value)
        assertTrue(moving.ids.value.isEmpty())

        local.place(DownloadedMedia(video, "/phone/a.mkv", audioOnly = false))
        api.started.clear()
        home.sendFromPhone(video.item.id, move = false)
        advanceUntilIdle()
        home.refresh("done again")
        advanceUntilIdle()
        assertEquals(false, api.started.single().audioOnly)
        assertEquals("a copy stays on the phone", 1, local.observeDownloaded().first().size)
    }

    @Test
    fun `a move cancelled at home is forgotten, so a later copy never deletes the phone copy`() = runTest {
        val moving = InMemoryKeptAtHome()
        val home = HomeDownloads(
            api,
            PhoneSide({ tokens }, { emptyList() }, { false }, { true }, InMemoryKeptAtHome(), moving),
            local,
            Operations(),
            notices,
            this,
            Pacing(pollMs = 1),
        )
        local.place(DownloadedMedia(video, "/phone/a.mkv", audioOnly = false))
        home.sendFromPhone(video.item.id, move = true)
        advanceUntilIdle()
        api.listed = listOf(job(HomeJobState.WAITING))
        home.refresh("waiting")
        api.listed = emptyList()
        home.refresh("cancelled at home")
        home.sendFromPhone(video.item.id, move = false)
        advanceUntilIdle()
        api.listed = listOf(job(HomeJobState.DONE))
        home.refresh("done")
        advanceUntilIdle()
        assertEquals("the copy stays on the phone", 1, local.observeDownloaded().first().size)
        assertTrue(moving.ids.value.isEmpty())
    }

    @Test
    fun `kept at home is not copied back, copy now copies anywhere, the setting stops copying`() = runTest {
        val kept = InMemoryKeptAtHome()
        var copyOnWifi = true
        unmetered = true
        val home = HomeDownloads(
            api,
            PhoneSide({ tokens }, { emptyList() }, { unmetered }, { copyOnWifi }, kept),
            local,
            Operations(),
            notices,
            this,
            Pacing(pollMs = 1),
        )
        api.listed = listOf(job(HomeJobState.DONE))
        home.deleteOnPhoneOnly(MediaItemId("abcdefghijk"))
        advanceUntilIdle()
        home.refresh("wifi")
        assertTrue("kept at home is not copied back", local.requested.isEmpty())

        unmetered = false
        home.copyNow(MediaItemId("abcdefghijk"))
        advanceUntilIdle()
        assertEquals(listOf(MediaItemId("abcdefghijk") to false), local.requested)
        assertTrue(kept.ids.value.isEmpty())

        local.requested.clear()
        unmetered = true
        copyOnWifi = false
        local.setFailed(MediaItemId("abcdefghijk"), "gone")
        home.refresh("setting off")
        assertTrue(local.requested.isEmpty())
    }

    @Test
    fun `a copy you cancelled is not copied again by itself, and a tap on copy now still copies`() = runTest {
        val home = home(this)
        val id = MediaItemId("abcdefghijk")
        unmetered = true
        local.setDownloading(id, 10, 1_000)
        local.cancel(id)
        api.listed = listOf(job(HomeJobState.DONE))

        home.refresh("on Wi-Fi")
        advanceUntilIdle()
        home.refresh("again")
        advanceUntilIdle()
        assertTrue("a cancelled copy is left alone", local.requested.isEmpty())

        home.copyNow(id)
        advanceUntilIdle()
        assertEquals(listOf(id to false), local.requested)
    }

    private class StaysFailed(private val inner: FakeDownloadManager) : DownloadManager by inner {
        val asked = mutableListOf<MediaItemId>()

        override suspend fun download(item: PlayableItem, audioOnly: Boolean, maxHeight: Int?) {
            asked += item.item.id
        }
    }

    private fun TestScope.copyingHome(manager: DownloadManager): HomeDownloads {
        unmetered = true
        return HomeDownloads(
            api,
            PhoneSide({ tokens }, { emptyList() }, { unmetered }, { true }),
            manager,
            Operations(),
            notices,
            this,
            Pacing(pollMs = 1),
        )
    }

    @Test
    fun `a copy that failed for lack of space is asked for once a session, not on every refresh`() = runTest {
        val id = MediaItemId("abcdefghijk")
        local.setFailed(id, "No space left on device")
        val manager = StaysFailed(local)
        val home = copyingHome(manager)
        api.listed = listOf(job(HomeJobState.DONE))

        repeat(3) {
            home.refresh("again $it")
            advanceUntilIdle()
        }

        assertEquals(listOf(id), manager.asked)
    }

    @Test
    fun `a copy that failed for good is never asked for again by itself`() = runTest {
        val id = MediaItemId("abcdefghijk")
        local.setFailed(id, "ERROR: Video unavailable. This video is private video")
        val manager = StaysFailed(local)
        val home = copyingHome(manager)
        api.listed = listOf(job(HomeJobState.DONE))

        repeat(3) {
            home.refresh("again $it")
            advanceUntilIdle()
        }

        assertTrue("asked ${manager.asked}", manager.asked.isEmpty())
        home.copyNow(id)
        advanceUntilIdle()
        assertEquals(listOf(id), manager.asked)
    }

    private fun soundHereVideoAtHome(failure: String, finishedAt: Long): StaysFailed {
        val id = MediaItemId("abcdefghijk")
        local.place(DownloadedMedia(video, "/phone/film.media", audioOnly = true))
        local.upgradesThatFailed.value =
            mapOf(id to FailedUpgrade(DownloadState.Failed(failure), soundOnly = false, askedAtEpochMs = 1_000))
        api.listed = listOf(job(HomeJobState.DONE).copy(finishedAtEpochMs = finishedAt))
        return StaysFailed(local)
    }

    @Test
    fun `a video that failed for good over the sound on the phone is not copied again by itself`() = runTest {
        val manager = soundHereVideoAtHome("ERROR: Video unavailable. This video is private video", finishedAt = 900)
        val home = copyingHome(manager)

        repeat(3) {
            home.refresh("again $it")
            advanceUntilIdle()
        }

        assertTrue("asked ${manager.asked}", manager.asked.isEmpty())
        home.copyNow(MediaItemId("abcdefghijk"))
        advanceUntilIdle()
        assertEquals("by hand it is", listOf(MediaItemId("abcdefghijk")), manager.asked)
    }

    @Test
    fun `a video whose picture only stopped on a bad line is still copied from the Pi by itself`() = runTest {
        val manager = soundHereVideoAtHome(pictureStopped(StoppedAt(40)).reason, finishedAt = 900)
        val home = copyingHome(manager)

        home.refresh("once")
        advanceUntilIdle()

        assertEquals(MediaItemId("abcdefghijk"), manager.asked.firstOrNull())
    }

    @Test
    fun `a video that failed over the sound is asked for once more a session, like any other copy`() = runTest {
        val manager = soundHereVideoAtHome("No space left on device", finishedAt = 900)
        val home = copyingHome(manager)

        repeat(3) {
            home.refresh("again $it")
            advanceUntilIdle()
        }

        assertEquals(listOf(MediaItemId("abcdefghijk")), manager.asked)
    }

    @Test
    fun `a file the Pi has finished since the copy failed is a new file, and is copied`() = runTest {
        val manager = soundHereVideoAtHome("ERROR: Video unavailable. This video is private video", finishedAt = 2_000)
        val home = copyingHome(manager)

        home.refresh("the Pi has it again")
        advanceUntilIdle()

        assertEquals(listOf(MediaItemId("abcdefghijk")), manager.asked)
    }

    @Test
    fun `the phone knows how much space is used and free at home`() = runTest {
        api.freeBytes = 312_000_000_000
        api.listed = listOf(
            job(HomeJobState.DONE).copy(bytes = 2_000, totalBytes = 2_000),
            job(HomeJobState.DOWNLOADING).copy(id = "another"),
        )
        val home = home(backgroundScope)
        home.refresh("test")
        assertEquals(StorageUsage(itemCount = 1, usedBytes = 2_000, freeBytes = 312_000_000_000), home.storage.value)
    }

    @Test
    fun `a new problem at home is told once and one already there at start is shown but not announced`() = runTest {
        val disk = HomeProblem("disk", HomeSeverity.WARNING, "⚠️ Only 12 GB free on the Pi")
        val ai = HomeProblem("ai", HomeSeverity.BROKEN, "❌ The AI service on the Pi is not answering")
        api.problems = listOf(disk)
        val home = home(backgroundScope)
        home.refresh("start")
        api.problems = listOf(disk, ai)
        home.refresh("later")
        home.refresh("again")
        assertEquals(listOf(disk, ai), home.problems.value)
        assertEquals(listOf("problem ❌ The AI service on the Pi is not answering"), notices.said)
    }

    @Test
    fun `move to the phone copies first and deletes at home only once the phone's copy has landed whole`() = runTest {
        val home = home(this)
        val id = MediaItemId("abcdefghijk")
        api.listed = listOf(job(HomeJobState.DONE))
        home.refresh("done")

        home.moveToPhone(id)
        advanceUntilIdle()
        assertEquals(listOf(id to false), local.requested)
        assertTrue("nothing deleted at home while the copy is on its way", api.cancelled.isEmpty())

        val copy = java.io.File.createTempFile("film", ".media").apply { writeBytes(ByteArray(10)) }
        local.place(DownloadedMedia(video, copy.path, audioOnly = false))
        home.refresh("the copy landed")
        advanceUntilIdle()

        assertEquals(listOf("abcdefghijk"), api.cancelled)
        copy.delete()
    }

    @Test
    fun `move to the phone leaves home's file when the copy is not the same size`() = runTest {
        val home = home(this)
        api.listed = listOf(job(HomeJobState.DONE))
        home.refresh("done")
        home.moveToPhone(MediaItemId("abcdefghijk"))
        advanceUntilIdle()

        val copy = java.io.File.createTempFile("film", ".media").apply { writeBytes(ByteArray(7)) }
        local.place(DownloadedMedia(video, copy.path, audioOnly = false))
        home.refresh("the copy landed short")
        advanceUntilIdle()

        assertTrue(api.cancelled.isEmpty())
        copy.delete()
    }

    private fun sharedFile(id: String, title: String, author: String?, thumbnail: String? = null) = HomeJob(
        id,
        PlayableItem(
            MediaItem(
                MediaItemId(id),
                SourceId("s"),
                title,
                publishedAt = null,
                duration = null,
                author = author,
                thumbnailUrl = thumbnail?.let(HttpUrl::of),
            ),
            PlayHandle.Podcast(),
        ).toBackup(),
        HomeJobState.DONE,
        audioOnly = false,
        bytes = 1_780_000_000,
        totalBytes = 1_780_000_000,
        fileKey = "one-file",
    )

    private val torrentJob = sharedFile("torrent:abc:1", "A.Made.Up.Film.2026.1080p", "A.Made.Up.Film.2026.1080p")
    private val jellyfinJob = sharedFile("jellyfin:0a1b2c3d", "A Made Up Film", null)

    @Test
    fun `two jobs for one file are one row under the nicer title, and each item still finds its own job`() = runTest {
        api.listed = listOf(torrentJob, jellyfinJob)
        val home = home(backgroundScope)

        home.refresh("both read")

        assertEquals(listOf("torrent:abc:1"), home.rows.value.map { it.id })
        assertEquals("A Made Up Film", home.rows.value.single().item.title)
        assertEquals(listOf("torrent:abc:1"), home.rowsRead.value.orEmpty().map { it.id })
        assertEquals(
            "a lookup by item id still answers for both",
            setOf(MediaItemId("torrent:abc:1"), MediaItemId("jellyfin:0a1b2c3d")),
            home.jobs.value.keys,
        )
    }

    @Test
    fun `the space used at home counts a shared file once`() = runTest {
        api.listed = listOf(torrentJob, jellyfinJob)
        val home = home(backgroundScope)

        home.refresh("both read")

        assertEquals(1, home.storage.value?.itemCount)
        assertEquals(1_780_000_000L, home.storage.value?.usedBytes)
    }

    @Test
    fun `copying home's files to the phone by itself copies a shared file once`() = runTest {
        unmetered = true
        api.listed = listOf(torrentJob, jellyfinJob)
        val home = home(this)

        home.refresh("both read")
        advanceUntilIdle()

        assertEquals(listOf(MediaItemId("torrent:abc:1") to false), local.requested)
    }

    @Test
    fun `a shared file already on the phone under its other name is not copied again`() = runTest {
        unmetered = true
        val onPhone = jellyfinJob.item.toPlayable()!!
        local.place(DownloadedMedia(onPhone, "/phone/film.mkv", audioOnly = false))
        api.listed = listOf(torrentJob, jellyfinJob)
        val home = home(this)

        home.refresh("both read")
        advanceUntilIdle()

        assertTrue("nothing copied: ${local.requested}", local.requested.isEmpty())
    }
}
