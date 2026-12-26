package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.ONLY_ITS_SOUND
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StoppedAt
import com.dewijones92.totum.domain.asPlayable
import com.dewijones92.totum.domain.pictureStoppedAt
import com.dewijones92.totum.domain.saysNoSmallerCopy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AReplacementThatFailsIsRememberedTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val item = MediaItem(
        id = MediaItemId("film"),
        sourceId = SourceId("s"),
        title = "A film",
        publishedAt = null,
        duration = null,
    ).asPlayable()
    private val id = item.item.id

    private class Answers(vararg answers: Any) : DownloadStrategy {
        private val left = ArrayDeque(answers.toList())
        val firm = mutableListOf<Boolean>()

        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> = flow {
            firm += heightIsFirm()
            target.parentFile?.mkdirs()
            when (val answer = left.removeFirst()) {
                is String -> emit(DownloadState.Failed(answer))
                is DownloadState.Downloaded -> {
                    target.writeText("sound")
                    emit(answer.copy(localPath = target.path))
                }
                is Int -> {
                    target.writeText("${answer}p")
                    emit(DownloadState.Downloaded(target.path, audioOnly, height = answer.takeUnless { audioOnly }))
                }
            }
        }
    }

    private val store = InMemoryDownloadStore()

    private fun TestScope.app(strategy: DownloadStrategy, job: Job = Job(), clock: Long = 1_000) =
        DefaultDownloadManager(
            temp.root,
            store,
            strategy,
            CoroutineScope(StandardTestDispatcher(testScheduler) + job),
            clockMs = { clock },
        )

    @Test
    fun `a video that fails for good over the sound is remembered across a restart, and the sound stays`() = runTest {
        val manager = app(Answers(0, GONE))
        manager.download(item, audioOnly = true)
        advanceUntilIdle()
        val sound = store.get(id)
        manager.download(item, audioOnly = false)
        advanceUntilIdle()

        val expected = mapOf(id to FailedUpgrade(DownloadState.Failed(GONE), soundOnly = false, askedAtEpochMs = 1_000))
        assertEquals(expected, manager.failedUpgrades.value)
        assertEquals(expected, app(Answers()).failedUpgrades.value)
        assertEquals(sound, store.get(id))
        assertEquals("0p", File((sound as DownloadState.Downloaded).localPath).readText())
    }

    @Test
    fun `a new ask, one that lands and a delete each forget the failure`() = runTest {
        val manager = app(Answers(0, GONE, GONE, 720, GONE))
        manager.download(item, audioOnly = true)
        advanceUntilIdle()
        manager.download(item, audioOnly = false)
        advanceUntilIdle()

        manager.download(item, audioOnly = false)
        assertEquals("asked again", emptyMap<MediaItemId, FailedUpgrade>(), manager.failedUpgrades.value)
        advanceUntilIdle()
        manager.retry(id)
        advanceUntilIdle()
        assertEquals("it landed", emptyMap<MediaItemId, FailedUpgrade>(), manager.failedUpgrades.value)

        manager.replace(item, audioOnly = false)
        advanceUntilIdle()
        assertEquals(setOf(id), manager.failedUpgrades.value.keys)
        manager.delete(id)
        assertEquals("deleted", emptyMap<MediaItemId, FailedUpgrade>(), manager.failedUpgrades.value)
    }

    @Test
    fun `a smaller copy that comes too large is given up, and the copy held stays`() = runTest {
        val answers = Answers(2160, 1440)
        val manager = app(answers)
        manager.download(item, audioOnly = false)
        advanceUntilIdle()
        val held = store.get(id)

        withFirmHeight { manager.replace(item, audioOnly = false, maxHeight = 1080) }
        advanceUntilIdle()

        assertTrue(manager.failedUpgrades.value.getValue(id).failure.saysNoSmallerCopy)
        assertEquals(held, store.get(id))
        assertEquals("2160p", File((held as DownloadState.Downloaded).localPath).readText())
        assertEquals(listOf(false, true), answers.firm)
    }

    @Test
    fun `sound that comes for a video never replaces the video held, whatever height was asked for`() = runTest {
        val sound = DownloadState.Downloaded("wherever it is put", audioOnly = true)
        val answers = Answers(2160, sound, sound)
        val manager = app(answers)
        manager.download(item, audioOnly = false)
        advanceUntilIdle()
        val held = store.get(id)

        withFirmHeight { manager.replace(item, audioOnly = false, maxHeight = 1080) }
        advanceUntilIdle()
        manager.replace(item, audioOnly = false, maxHeight = 1080)
        advanceUntilIdle()

        assertEquals("each asked for once, not over and over", listOf(false, true, false), answers.firm)
        assertEquals(DownloadState.Failed(ONLY_ITS_SOUND), manager.failedUpgrades.value.getValue(id).failure)
        assertEquals(held, store.get(id))
        assertEquals("2160p", File((held as DownloadState.Downloaded).localPath).readText())
    }

    private val pictureStopped =
        DownloadState.Downloaded("put where it goes", audioOnly = true, pictureStoppedAt = StoppedAt(40))

    private fun streamsAreKept() = temp.root.listFiles()!!.any { it.name.endsWith(".parts") }

    private fun keepSomeStreams() = File(temp.root, DownloadFileNames.current(id)).keptStreamsDir().run {
        mkdirs()
        File(this, "video").writeText("half")
    }

    @Test
    fun `a sound given because its picture stopped says so, also after a restart, and Retry asks for the video`() =
        runTest {
            keepSomeStreams()
            val manager = app(Answers(pictureStopped, 720))
            manager.download(item, audioOnly = false)
            advanceUntilIdle()

            assertEquals(StoppedAt(40), (manager.observe(id).first() as DownloadState.Downloaded).pictureStoppedAt)
            val afterARestart = app(Answers()).observe(id).first() as DownloadState.Downloaded
            assertEquals(StoppedAt(40), afterARestart.pictureStoppedAt)
            val onTheDownloadsPage = manager.observeDownloaded().first().single().state
            assertEquals("the Downloads page says it too", StoppedAt(40), onTheDownloadsPage.pictureStoppedAt)
            assertTrue("the half picture stays for later", streamsAreKept())

            manager.retry(id)
            advanceUntilIdle()

            val video = manager.observe(id).first() as DownloadState.Downloaded
            assertEquals(false, video.audioOnly)
            assertEquals(null, video.pictureStoppedAt)
            assertTrue("the whole video needs no half picture", !streamsAreKept())
        }

    @Test
    fun `a picture that stops over the sound held brings its sound and leaves the half picture, a delete neither`() =
        runTest {
            keepSomeStreams()
            val manager = app(Answers(0, pictureStopped.copy(pictureStoppedAt = StoppedAt(60, refused = true))))
            manager.download(item, audioOnly = true)
            advanceUntilIdle()
            manager.download(item, audioOnly = false)
            advanceUntilIdle()

            val held = manager.observe(id).first() as DownloadState.Downloaded
            assertEquals("sound", File(held.localPath).readText())
            assertEquals(StoppedAt(60, refused = true), held.pictureStoppedAt)
            assertTrue(streamsAreKept())

            manager.delete(id)
            assertTrue(!streamsAreKept())
        }

    @Test
    fun `a picture that stops over the video held leaves that video, and the half picture stays for later`() = runTest {
        val manager = app(Answers(720, pictureStopped))
        manager.download(item, audioOnly = false)
        advanceUntilIdle()
        keepSomeStreams()
        manager.replace(item, audioOnly = false, maxHeight = 1080)
        advanceUntilIdle()

        val held = manager.observe(id).first() as DownloadState.Downloaded
        assertEquals("720p", File(held.localPath).readText())
        assertEquals(null, held.pictureStoppedAt)
        assertEquals(null, manager.observeDownloaded().first().single().pictureStoppedAt)
        assertEquals(StoppedAt(40), manager.failedUpgrades.value.getValue(id).failure.pictureStoppedAt)
        assertTrue(streamsAreKept())
    }

    @Test
    fun `the sound asked for on purpose replaces the video held`() = runTest {
        val manager = app(Answers(2160, 0))
        manager.download(item, audioOnly = false)
        advanceUntilIdle()

        manager.replace(item, audioOnly = true)
        advanceUntilIdle()

        assertTrue((store.get(id) as DownloadState.Downloaded).audioOnly)
    }

    @Test
    fun `an ordinary height choice takes what comes, however large`() = runTest {
        val manager = app(Answers(2160, 1440))
        manager.download(item, audioOnly = false)
        advanceUntilIdle()

        manager.replace(item, audioOnly = false, maxHeight = 1080)
        advanceUntilIdle()

        assertEquals(1440, (store.get(id) as DownloadState.Downloaded).height)
    }

    @Test
    fun `a smaller copy is still the thing asked for after the app stopped half-way, and on Retry`() = runTest {
        val firstRun = Job()
        val manager = app(Answers(2160, "Read timed out"), firstRun)
        manager.download(item, audioOnly = false)
        advanceUntilIdle()
        withFirmHeight { manager.replace(item, audioOnly = false, maxHeight = 1080) }
        runCurrent()
        firstRun.cancel()
        advanceUntilIdle()

        val answers = Answers(GONE, 720)
        val next = app(answers)
        advanceUntilIdle()
        next.retry(id)
        advanceUntilIdle()

        assertEquals(listOf(true, true), answers.firm)
        assertEquals(720, (store.get(id) as DownloadState.Downloaded).height)
    }

    @Test
    fun `a cancelled replacement counts as cancelled by you`() = runTest {
        val manager = app(Answers(0, "Read timed out"))
        manager.download(item, audioOnly = true)
        advanceUntilIdle()
        manager.download(item, audioOnly = false)
        runCurrent()

        manager.cancel(id)
        advanceUntilIdle()

        assertEquals(setOf(id), manager.cancelledByUser.value)
        assertTrue((store.get(id) as DownloadState.Downloaded).audioOnly)
    }

    private companion object {
        const val GONE = "Join this channel to get access to members-only content"
    }
}
