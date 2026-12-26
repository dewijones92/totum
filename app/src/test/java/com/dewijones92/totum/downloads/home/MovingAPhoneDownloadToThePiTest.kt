package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.backup.BackupItem
import com.dewijones92.totum.data.backup.toBackup
import com.dewijones92.totum.data.download.fake.FakeDownloadManager
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.HomeJobState
import com.dewijones92.totum.data.home.HomeJobsApi
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.operations.Operations
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class MovingAPhoneDownloadToThePiTest {

    @get:Rule
    val temp = TemporaryFolder()

    private class Notices : HomeNotices {
        val said = mutableListOf<String>()
        override fun started(title: String) { said += "started $title" }
        override fun ready(title: String) { said += "ready $title" }
        override fun refused(title: String, why: String) { said += "refused $title: $why" }
        override fun problem(key: String, text: String) { said += "problem $text" }
        override fun uploadStopped(title: String) { said += "stopped $title" }
    }

    private class AnUploadThatNeverEnds(private val pi: FakeHomeApi) : HomeJobsApi by pi {
        var asked = 0
        override suspend fun upload(
            item: BackupItem,
            audioOnly: Boolean,
            file: File,
            onSent: (sent: Long, total: Long) -> Unit,
        ): HomeAnswer<Unit> {
            asked++
            awaitCancellation()
        }
    }

    private val film = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A film", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")),
    )
    private val id = film.item.id
    private val pi = FakeHomeApi()
    private val notices = Notices()
    private val phone = FakeDownloadManager()
    private val operations = Operations()
    private val moving = InMemoryKeptAtHome()

    private fun home(scope: CoroutineScope, api: HomeJobsApi = pi) = HomeDownloads(
        api,
        PhoneSide({ null }, { emptyList() }, { false }, moving = moving),
        phone,
        operations,
        notices,
        scope,
        Pacing(pollMs = 1),
    )

    private fun onThePhone(audioOnly: Boolean = false, bytes: Int = 2_000) {
        val file = temp.newFile().apply { writeBytes(ByteArray(bytes)) }
        phone.place(DownloadedMedia(film, file.path, audioOnly))
    }

    private fun listed(state: HomeJobState, audioOnly: Boolean = false) {
        pi.listed = listOf(HomeJob(id.value, film.toBackup(), state, audioOnly, bytes = 2_000, totalBytes = 2_000))
    }

    private suspend fun phoneStillHasIt() = phone.observeDownloaded().first().any { it.item.id == id }

    @Test
    fun `a move sends the file itself, and the phone's copy goes only once the Pi lists it`() = runTest {
        onThePhone()
        val home = home(this)

        home.sendFromPhone(id, move = true)
        advanceUntilIdle()

        assertEquals(listOf(id.value), pi.uploaded)
        assertTrue("the file was there, so the Pi is not asked to fetch it again", pi.started.isEmpty())
        assertTrue("the Pi has not listed it yet", phoneStillHasIt())

        listed(HomeJobState.DONE)
        home.refresh("the Pi lists it")
        advanceUntilIdle()

        assertFalse(phoneStillHasIt())
        assertTrue(moving.ids.value.isEmpty())
    }

    @Test
    fun `a copy leaves the phone's file alone however often the Pi says it has it`() = runTest {
        onThePhone()
        val home = home(this)

        home.sendFromPhone(id, move = false)
        advanceUntilIdle()
        listed(HomeJobState.DONE)
        repeat(3) { home.refresh("again") }
        advanceUntilIdle()

        assertEquals(listOf(id.value), pi.uploaded)
        assertTrue(phoneStillHasIt())
    }

    @Test
    fun `a sound-only copy already on the Pi does not cost the phone its video while the video is sent`() = runTest {
        onThePhone(audioOnly = false)
        val home = home(this, AnUploadThatNeverEnds(pi))
        home.sendFromPhone(id, move = true)
        runCurrent()

        listed(HomeJobState.DONE, audioOnly = true)
        home.refresh("the Pi has only the sound")
        runCurrent()
        assertTrue("the only picture was deleted while it was still being sent", phoneStillHasIt())
        assertTrue("the move still stands", id.value in moving.ids.value)

        listed(HomeJobState.DONE, audioOnly = false)
        home.refresh("the Pi has the video")
        runCurrent()
        assertFalse(phoneStillHasIt())

        operations.running.value.forEach { operations.cancel(it.id) }
    }

    @Test
    fun `a move the Pi refuses keeps the phone's copy, and a later copy on the Pi does not delete it`() = runTest {
        onThePhone()
        pi.refuseUpload = "❌ The Pi is already fetching that one"
        val home = home(this)

        home.sendFromPhone(id, move = true)
        advanceUntilIdle()
        assertEquals(listOf("refused A film: ❌ The Pi is already fetching that one"), notices.said)

        listed(HomeJobState.DONE)
        home.refresh("the Pi fetched it from the web")
        advanceUntilIdle()

        assertTrue(phoneStillHasIt())
    }

    @Test
    fun `with only the sound on the Pi, a video refused or lost on the way ends the move and says why`() = runTest {
        onThePhone(audioOnly = false)
        listed(HomeJobState.DONE, audioOnly = true)
        val home = home(this)
        home.refresh("the Pi has only the sound")
        val reasons = listOf("❌ The Pi is already fetching that one", "❌ The Pi did not answer")

        reasons.forEach { why ->
            pi.refuseUpload = why
            home.sendFromPhone(id, move = true)
            advanceUntilIdle()
            home.refresh("after: $why")
            advanceUntilIdle()

            assertTrue("the move still waits after: $why", moving.ids.value.isEmpty())
            assertTrue(phoneStillHasIt())
        }

        assertEquals(reasons.map { "refused A film: $it" }, notices.said)
    }

    @Test
    fun `with only the sound on the Pi, a video stopped part way ends the move and says so`() = runTest {
        onThePhone(audioOnly = false)
        listed(HomeJobState.DONE, audioOnly = true)
        val home = home(this, AnUploadThatNeverEnds(pi))
        home.sendFromPhone(id, move = true)
        runCurrent()
        home.refresh("while it is being sent")

        operations.cancel(operations.running.value.single().id)
        advanceUntilIdle()
        home.refresh("after it was stopped")
        advanceUntilIdle()

        assertEquals(listOf("stopped A film"), notices.said)
        assertTrue(phoneStillHasIt())
        assertTrue(moving.ids.value.isEmpty())
    }

    /** The app was closed half way, so the move is remembered and nothing is sending the video any more. */
    @Test
    fun `with only the sound on the Pi, a move left from before the app closed ends and says so once`() = runTest {
        onThePhone(audioOnly = false)
        moving.keep(id.value)
        listed(HomeJobState.DONE, audioOnly = true)
        val home = home(this)

        repeat(2) { home.refresh("the app is open again") }
        advanceUntilIdle()

        val said = notices.said.single()
        assertTrue(said, said.startsWith("refused A film") && "this phone keeps its video" in said)
        assertTrue(moving.ids.value.isEmpty())

        listed(HomeJobState.DONE, audioOnly = false)
        home.refresh("the Pi got the video some other way")
        advanceUntilIdle()
        assertTrue("a move that was called off still deleted", phoneStillHasIt())
    }

    @Test
    fun `with nothing on the Pi, a move left from before the app closed ends and says so once`() = runTest {
        mapOf(false to "video", true to "sound").forEach { (audioOnly, kept) ->
            notices.said.clear()
            pi.listed = emptyList()
            onThePhone(audioOnly)
            moving.keep(id.value)
            val home = home(this)

            repeat(2) { home.refresh("the app is open again") }
            advanceUntilIdle()

            assertEquals(
                listOf("refused A film: sending stopped when the app closed; this phone keeps its $kept"),
                notices.said,
            )
            assertTrue(moving.ids.value.isEmpty())

            listed(HomeJobState.DONE, audioOnly)
            home.refresh("the Pi got it some other way")
            advanceUntilIdle()
            assertTrue("a move that was called off still deleted", phoneStillHasIt())
        }
    }

    @Test
    fun `a move left from before the app closed claims nothing about a file the phone no longer has`() = runTest {
        phone.place(DownloadedMedia(film, File(temp.root, "gone.mp4").path, audioOnly = false))
        val onThePi = listOf({ pi.listed = emptyList() }, { listed(HomeJobState.DONE, audioOnly = true) })
        onThePi.forEach { listNow ->
            listNow()
            moving.keep(id.value)
            val home = home(this)

            home.refresh("the app is open again")
            advanceUntilIdle()

            assertTrue("${pi.listed}: ${notices.said}", notices.said.isEmpty())
            assertTrue(moving.ids.value.isEmpty())
        }
    }

    @Test
    fun `a file too big for the Pi is refused on the phone, before a byte is sent`() = runTest {
        onThePhone(bytes = 2_000)
        pi.uploadLimit = 1_999
        val home = home(this)
        home.refresh("start")

        home.sendFromPhone(id, move = true)
        advanceUntilIdle()

        assertTrue(pi.uploaded.isEmpty())
        assertTrue(notices.said.single(), notices.said.single().startsWith("refused A film"))
        assertTrue(phoneStillHasIt())
        assertTrue(moving.ids.value.isEmpty())
    }

    @Test
    fun `stopping a move from the strip keeps the phone's copy and says it stopped`() = runTest {
        onThePhone()
        val home = home(this, AnUploadThatNeverEnds(pi))
        home.sendFromPhone(id, move = true)
        runCurrent()

        operations.cancel(operations.running.value.single().id)
        advanceUntilIdle()
        listed(HomeJobState.DONE)
        home.refresh("a copy got there some other way")
        advanceUntilIdle()

        assertEquals("stopped A film", notices.said.first())
        assertTrue(phoneStillHasIt())
        assertTrue(operations.running.value.isEmpty())
    }

    @Test
    fun `asking twice sends the file once`() = runTest {
        onThePhone()
        val slow = AnUploadThatNeverEnds(pi)
        val home = home(this, slow)

        home.sendFromPhone(id, move = true)
        runCurrent()
        home.sendFromPhone(id, move = true)
        runCurrent()

        assertEquals(1, slow.asked)
        operations.cancel(operations.running.value.single().id)
    }
}
