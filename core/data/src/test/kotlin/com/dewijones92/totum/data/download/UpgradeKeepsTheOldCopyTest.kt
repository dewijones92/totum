package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.STREAM_COPY_SUFFIX
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
class UpgradeKeepsTheOldCopyTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val item = MediaItem(
        id = MediaItemId("rachel"),
        sourceId = SourceId("ms-rachel"),
        title = "Songs for Littles",
        publishedAt = null,
        duration = null,
    ).asPlayable()

    private class SoundThenHeldVideo : DownloadStrategy {
        val videoStarted = CompletableDeferred<Unit>()
        val videoEnds = CompletableDeferred<String?>()
        var videoTarget: File? = null

        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> = flow {
            target.parentFile?.mkdirs()
            if (audioOnly) {
                target.writeText("the sound")
                emit(DownloadState.Downloaded(target.path, audioOnly = true))
                return@flow
            }
            videoTarget = target
            target.writeText("half a video")
            emit(DownloadState.Downloading(1, 2))
            videoStarted.complete(Unit)
            val failure = videoEnds.await()
            if (failure != null) {
                emit(DownloadState.Failed(failure))
            } else {
                target.writeText("the whole video")
                emit(DownloadState.Downloaded(target.path, audioOnly = false))
            }
        }
    }

    private class VideoThatFailsFirst(vararg reasons: String) : DownloadStrategy {
        private val failures = ArrayDeque(reasons.toList())
        var target: File? = null
        val partsFoundAtStart = mutableListOf<Boolean>()

        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> = flow {
            target.parentFile?.mkdirs()
            if (audioOnly) {
                target.writeText("the sound")
                emit(DownloadState.Downloaded(target.path, audioOnly = true))
                return@flow
            }
            this@VideoThatFailsFirst.target = target
            partsFoundAtStart += target.engineWorkDir().exists()
            target.engineWorkDir().mkdirs()
            File(target.engineWorkDir(), "video.mp4.part").writeText("half")
            emit(DownloadState.Downloading(1, 2))
            val failure = failures.removeFirstOrNull()
            if (failure != null) {
                emit(DownloadState.Failed(failure))
            } else {
                target.writeText("the whole video")
                emit(DownloadState.Downloaded(target.path, audioOnly = false))
            }
        }
    }

    private fun TestScope.appOf(job: Job) = CoroutineScope(StandardTestDispatcher(testScheduler) + job)

    private fun TestScope.told(manager: DownloadManager): List<DownloadState> {
        val told = mutableListOf<DownloadState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.events().collect { told += it.state }
        }
        return told
    }

    private suspend fun TestScope.soundOnDisk(strategy: DownloadStrategy, app: CoroutineScope = this):
        Pair<DefaultDownloadManager, DownloadStore> {
        val store = InMemoryDownloadStore()
        val manager = DefaultDownloadManager(temp.root, store, strategy, app)
        manager.download(item, audioOnly = true)
        advanceUntilIdle()
        return manager to store
    }

    private fun DownloadState.file(): File = File((this as DownloadState.Downloaded).localPath)

    @Test
    fun `while the video downloads the sound copy is still on the phone and playable`() = runTest {
        val strategy = SoundThenHeldVideo()
        val (manager, store) = soundOnDisk(strategy)
        val sound = store.get(item.item.id)

        manager.download(item, audioOnly = false)
        strategy.videoStarted.await()
        advanceUntilIdle()

        assertEquals(sound, store.get(item.item.id))
        assertEquals(listOf(item.item.id), store.observeDownloaded().first().map { it.item.id })
        strategy.videoEnds.complete(null)
        advanceUntilIdle()
    }

    @Test
    fun `an app that dies mid-upgrade goes on from the bytes it had, with the sound copy playable meanwhile`() =
        runTest {
            val firstRun = Job()
            val strategy = SoundThenHeldVideo()
            val (manager, store) = soundOnDisk(strategy, appOf(firstRun))
            val sound = store.get(item.item.id)
            manager.download(item, audioOnly = false)
            advanceUntilIdle()
            val halfFetched = File("${strategy.videoTarget!!.path}.part").apply { writeText("half") }
            val engineFolder = strategy.videoTarget!!.engineWorkDir().apply { mkdirs() }
            firstRun.cancel()
            advanceUntilIdle()

            val again = SoundThenHeldVideo()
            val next = DefaultDownloadManager(temp.root, store, again, this)
            advanceUntilIdle()

            assertEquals(setOf(item.item.id), next.upgradesPending.value)
            assertEquals(sound, store.get(item.item.id))
            assertEquals("the sound", sound.file().readText())
            assertTrue("the bytes already fetched are kept for it", halfFetched.exists() && engineFolder.exists())

            again.videoEnds.complete(null)
            advanceUntilIdle()

            assertFalse((store.get(item.item.id) as DownloadState.Downloaded).audioOnly)
            assertEquals("the whole video", store.get(item.item.id).file().readText())
            assertEquals(emptySet<MediaItemId>(), next.upgradesPending.value)
            assertFalse(halfFetched.exists() || engineFolder.exists())
        }

    @Test
    fun `what an upgrade nobody is waiting for left behind is cleared at start-up, folders too`() = runTest {
        val (_, store) = soundOnDisk(SoundThenHeldVideo())
        val sound = store.get(item.item.id)
        val halfVideo = File(temp.root, DownloadFileNames.currentUpgrade(item.item.id)).apply { writeText("half") }
        val halfFetched = File("${halfVideo.path}.part").apply { writeText("half") }
        val origin = File("${halfFetched.path}.origin").apply { writeText("8\n") }
        val engineFolder = halfVideo.engineWorkDir().apply { mkdirs() }
        File(engineFolder, "video.mp4.part").writeText("half")

        DefaultDownloadManager(temp.root, store, SoundThenHeldVideo(), this)
        advanceUntilIdle()

        assertEquals(sound, store.get(item.item.id))
        assertEquals("the sound", sound.file().readText())
        assertFalse(halfVideo.exists() || halfFetched.exists() || origin.exists())
        assertFalse("the engine's folder of parts is cleared too", engineFolder.exists())
    }

    @Test
    fun `an upgrade that keeps dying with the app is given up after two fresh starts, and the sound stays`() =
        runTest {
            val said = mutableListOf<String>()
            val before = Diag.sink
            Diag.sink = Diag.Sink { _, _, message, _ -> said += message }
            var run = Job()
            val (manager, store) = soundOnDisk(SoundThenHeldVideo(), appOf(run))
            val sound = store.get(item.item.id)
            manager.download(item, audioOnly = false)
            advanceUntilIdle()

            val stillWaiting = List(3) {
                run.cancel()
                advanceUntilIdle()
                run = Job()
                val next = DefaultDownloadManager(temp.root, store, SoundThenHeldVideo(), appOf(run))
                advanceUntilIdle()
                next.upgradesPending.value.isNotEmpty()
            }
            run.cancel()
            Diag.sink = before

            assertEquals(listOf(true, true, false), stillWaiting)
            assertTrue("the log names the copy that is kept: $said", said.any { "the sound copy is kept" in it })
            assertEquals(sound, store.get(item.item.id))
            assertEquals("the sound", sound.file().readText())
            assertFalse(File(temp.root, DownloadFileNames.currentUpgrade(item.item.id)).exists())
        }

    @Test
    fun `a network error pauses an upgrade, and it lands by itself from the bytes it had`() = runTest {
        val strategy = VideoThatFailsFirst("Read timed out. (read timeout=45)")
        val (manager, store) = soundOnDisk(strategy)
        val sound = store.get(item.item.id)
        val told = told(manager)

        manager.download(item, audioOnly = false)
        runCurrent()

        assertEquals(sound, store.get(item.item.id))
        assertEquals("the sound", sound.file().readText())
        assertEquals(setOf(item.item.id), manager.upgradesPending.value)
        assertTrue("nothing is reported as failed: $told", told.none { it is DownloadState.Failed })

        advanceUntilIdle()

        assertEquals("the second try finds the first one's parts", listOf(false, true), strategy.partsFoundAtStart)
        assertEquals("the whole video", store.get(item.item.id).file().readText())
        assertTrue("nothing is reported as failed: $told", told.none { it is DownloadState.Failed })
        assertEquals(emptySet<MediaItemId>(), manager.upgradesPending.value)
    }

    @Test
    fun `cancelling a paused upgrade leaves the sound copy and none of the parts`() = runTest {
        val strategy = VideoThatFailsFirst("Read timed out. (read timeout=45)")
        val (manager, store) = soundOnDisk(strategy)
        val sound = store.get(item.item.id)
        manager.download(item, audioOnly = false)
        runCurrent()

        manager.cancel(item.item.id)
        advanceUntilIdle()

        assertEquals(sound, store.get(item.item.id))
        assertEquals("the sound", sound.file().readText())
        assertFalse(strategy.target!!.engineWorkDir().exists())
        assertEquals(emptySet<MediaItemId>(), manager.upgradesPending.value)
        assertEquals("it was not tried again", 1, strategy.partsFoundAtStart.size)
    }

    @Test
    fun `Retry after an upgrade failed asks for the video again and never drops the sound first`() = runTest {
        val strategy = VideoThatFailsFirst(GONE_FOR_GOOD)
        val (manager, store) = soundOnDisk(strategy)
        val told = told(manager)
        manager.download(item, audioOnly = false)
        advanceUntilIdle()

        manager.retry(item.item.id)
        assertTrue("the sound went at the tap", (store.get(item.item.id) as DownloadState.Downloaded).audioOnly)
        advanceUntilIdle()

        assertTrue("the row never said it was gone: $told", told.none { it is DownloadState.NotDownloaded })
        assertEquals("the whole video", store.get(item.item.id).file().readText())
    }

    @Test
    fun `a stream half copied out when the app stopped is cleared, and the finished copy stays`() = runTest {
        val (_, store) = soundOnDisk(SoundThenHeldVideo())
        val sound = store.get(item.item.id)
        val halfCopied = File("${sound.file().path}$STREAM_COPY_SUFFIX").apply { writeText("half") }

        DefaultDownloadManager(
            temp.root,
            store,
            SoundThenHeldVideo(),
            CoroutineScope(UnconfinedTestDispatcher(testScheduler))
        )
        advanceUntilIdle()

        assertFalse(halfCopied.exists())
        assertEquals(sound, store.get(item.item.id))
        assertEquals("the sound", sound.file().readText())
    }

    @Test
    fun `a cancelled upgrade leaves the sound copy and its record`() = runTest {
        val strategy = SoundThenHeldVideo()
        val (manager, store) = soundOnDisk(strategy)
        val sound = store.get(item.item.id)

        manager.download(item, audioOnly = false)
        strategy.videoStarted.await()
        manager.cancel(item.item.id)
        advanceUntilIdle()

        assertEquals(sound, store.get(item.item.id))
        assertEquals("the sound", sound.file().readText())
        assertFalse("the half video is gone", strategy.videoTarget!!.exists())
    }

    @Test
    fun `an upgrade that can never succeed leaves the sound copy and its record, and none of the parts`() = runTest {
        val strategy = VideoThatFailsFirst(GONE_FOR_GOOD)
        val (manager, store) = soundOnDisk(strategy)
        val sound = store.get(item.item.id)
        val told = told(manager)

        manager.download(item, audioOnly = false)
        advanceUntilIdle()

        assertEquals("the notification says it failed", DownloadState.Failed(GONE_FOR_GOOD), told.last())
        assertEquals(sound, store.get(item.item.id))
        assertEquals("the sound", sound.file().readText())
        assertFalse(strategy.target!!.engineWorkDir().exists())
        assertEquals(emptySet<MediaItemId>(), manager.upgradesPending.value)
    }

    @Test
    fun `a finished upgrade replaces the sound with the video at the item's own path`() = runTest {
        val strategy = SoundThenHeldVideo()
        val (manager, store) = soundOnDisk(strategy)
        val soundPath = store.get(item.item.id).file().path

        manager.download(item, audioOnly = false)
        strategy.videoStarted.await()
        strategy.videoEnds.complete(null)
        advanceUntilIdle()

        val video = store.get(item.item.id) as DownloadState.Downloaded
        assertFalse(video.audioOnly)
        assertEquals(soundPath, video.localPath)
        assertEquals("the whole video", File(video.localPath).readText())
        assertFalse(strategy.videoTarget!!.exists() && strategy.videoTarget!!.path != soundPath)
    }

    private companion object {
        const val GONE_FOR_GOOD = "Join this channel to get access to members-only content"
    }
}
