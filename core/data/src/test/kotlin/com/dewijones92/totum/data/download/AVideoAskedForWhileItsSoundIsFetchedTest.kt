package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
class AVideoAskedForWhileItsSoundIsFetchedTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val id = MediaItemId("aaaaaaaaaaa")

    private val video = PlayableItem(
        MediaItem(id, SourceId("s"), "Songs for Littles", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=aaaaaaaaaaa")),
    )

    private val store = InMemoryDownloadStore()

    private class HeldSound : DownloadStrategy {
        val soundEnds = CompletableDeferred<String?>()
        val fetched = mutableListOf<String>()
        val heights = mutableListOf<Int?>()

        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
            download(item, target, audioOnly, maxHeight = null)

        override fun download(
            item: PlayableItem,
            target: File,
            audioOnly: Boolean,
            maxHeight: Int?,
        ): Flow<DownloadState> = flow {
            fetched += if (audioOnly) "sound" else "video"
            target.parentFile?.mkdirs()
            emit(DownloadState.Downloading(1, 2))
            if (audioOnly) {
                target.engineWorkDir().mkdirs()
                File(target.engineWorkDir(), "sound.m4a.part").writeText("half")
                val failure = soundEnds.await()
                if (failure != null) {
                    emit(DownloadState.Failed(failure))
                    return@flow
                }
            } else {
                heights += maxHeight
                assertFalse("the video found the sound's parts", target.engineWorkDir().exists())
            }
            target.writeText(if (audioOnly) "the sound" else "the video")
            emit(DownloadState.Downloaded(target.path, audioOnly = audioOnly))
        }
    }

    private fun manager(
        strategy: DownloadStrategy,
        app: CoroutineScope,
        onDownloaded: suspend (PlayableItem) -> Unit = {},
    ) = DefaultDownloadManager(temp.root, store, strategy, app, onDownloaded)

    private fun TestScope.appOf(job: Job) = CoroutineScope(StandardTestDispatcher(testScheduler) + job)

    private suspend fun assertTheVideoIsHeld() {
        val held = store.get(id) as DownloadState.Downloaded
        assertFalse("only the sound is on the phone", held.audioOnly)
        assertEquals("the video", File(held.localPath).readText())
    }

    @Test
    fun `the video follows the sound, which is fetched once and never beside it`() = runTest {
        val strategy = HeldSound()
        val manager = manager(strategy, this)
        manager.download(video, audioOnly = true)
        runCurrent()

        manager.download(video, audioOnly = false, maxHeight = 720)
        runCurrent()

        assertEquals("nothing is fetched beside the sound", listOf("sound"), strategy.fetched)
        assertEquals(setOf(id), manager.upgradesPending.value)

        strategy.soundEnds.complete(null)
        advanceUntilIdle()

        assertEquals(listOf("sound", "video"), strategy.fetched)
        assertEquals(listOf<Int?>(720), strategy.heights)
        assertTheVideoIsHeld()
        assertEquals(emptySet<MediaItemId>(), manager.upgradesPending.value)
    }

    @Test
    fun `the video asked for when the sound has landed but its job is still finishing up follows too, once`() =
        runTest {
            val strategy = HeldSound().apply { soundEnds.complete(null) }
            val finishingUp = CompletableDeferred<Unit>()
            val manager = manager(strategy, this) { finishingUp.await() }
            manager.download(video, audioOnly = true)
            runCurrent()
            assertTrue((store.get(id) as DownloadState.Downloaded).audioOnly)

            manager.download(video, audioOnly = false, maxHeight = 720)
            manager.download(video, audioOnly = false, maxHeight = 720)
            assertEquals(setOf(id), manager.upgradesPending.value)
            finishingUp.complete(Unit)
            advanceUntilIdle()

            assertEquals(listOf("sound", "video"), strategy.fetched)
            assertEquals(listOf<Int?>(720), strategy.heights)
            assertTheVideoIsHeld()
            assertEquals(emptySet<MediaItemId>(), manager.upgradesPending.value)
        }

    @Test
    fun `asking for the sound again while it is fetched does not ask for the video`() = runTest {
        val strategy = HeldSound()
        val manager = manager(strategy, this)
        manager.download(video, audioOnly = true)
        runCurrent()

        manager.download(video, audioOnly = true)
        strategy.soundEnds.complete(null)
        advanceUntilIdle()

        assertEquals(listOf("sound"), strategy.fetched)
        assertTrue((store.get(id) as DownloadState.Downloaded).audioOnly)
    }

    @Test
    fun `a sound waiting to try again gives way to the video, and its parts go`() = runTest {
        val strategy = HeldSound()
        val manager = manager(strategy, this)
        manager.download(video, audioOnly = true)
        strategy.soundEnds.complete("Read timed out. (read timeout=45)")
        runCurrent()
        assertTrue(store.get(id) is DownloadState.Downloading)

        manager.download(video, audioOnly = false)
        advanceUntilIdle()

        assertEquals(listOf("sound", "video"), strategy.fetched)
        assertTheVideoIsHeld()
    }

    @Test
    fun `a cancel of the sound drops the video asked for after it`() = runTest {
        val strategy = HeldSound()
        val manager = manager(strategy, this)
        manager.download(video, audioOnly = true)
        runCurrent()
        manager.download(video, audioOnly = false)

        manager.cancel(id)
        advanceUntilIdle()

        assertEquals(listOf("sound"), strategy.fetched)
        assertEquals(DownloadState.NotDownloaded, store.get(id))
        assertEquals(emptySet<MediaItemId>(), manager.upgradesPending.value)
    }

    @Test
    fun `the video is still wanted after the app stopped while the sound was fetched`() = runTest {
        val firstRun = Job()
        val first = manager(HeldSound(), appOf(firstRun))
        first.download(video, audioOnly = true)
        runCurrent()
        first.download(video, audioOnly = false, maxHeight = 720)
        firstRun.cancel()
        advanceUntilIdle()

        val strategy = HeldSound().apply { soundEnds.complete(null) }
        manager(strategy, this)
        advanceUntilIdle()

        assertEquals(listOf("sound", "video"), strategy.fetched)
        assertEquals(listOf<Int?>(720), strategy.heights)
        assertTheVideoIsHeld()
    }

    @Test
    fun `a sound that can never be fetched is recorded as the video that was asked for, and Retry asks for that`() =
        runTest {
            val strategy = HeldSound()
            val manager = manager(strategy, this)
            manager.download(video, audioOnly = true)
            runCurrent()
            manager.download(video, audioOnly = false)
            strategy.soundEnds.complete("Join this channel to get access to members-only content")
            advanceUntilIdle()

            assertTrue(store.get(id) is DownloadState.Failed)
            assertEquals(false, store.request(id)?.audioOnly)
            assertEquals(emptySet<MediaItemId>(), manager.upgradesPending.value)

            manager.retry(id)
            advanceUntilIdle()

            assertEquals(listOf("sound", "video"), strategy.fetched)
            assertTheVideoIsHeld()
        }

    @Test
    fun `a sound the app keeps dying during is given up as the video that was asked for, and Retry asks for that`() =
        runTest {
            repeat(3) { run ->
                val app = Job()
                val manager = manager(HeldSound(), appOf(app))
                if (run == 0) manager.download(video, audioOnly = true)
                runCurrent()
                if (run == 0) manager.download(video, audioOnly = false, maxHeight = 720)
                assertTrue("run $run", store.get(id) is DownloadState.Downloading)
                app.cancel()
                advanceUntilIdle()
            }

            val strategy = HeldSound()
            val manager = manager(strategy, this)
            advanceUntilIdle()

            assertTrue(store.get(id) is DownloadState.Failed)
            assertEquals(false, store.request(id)?.audioOnly)
            assertEquals(emptySet<MediaItemId>(), manager.upgradesPending.value)

            manager.retry(id)
            advanceUntilIdle()

            assertEquals(listOf("video"), strategy.fetched)
            assertEquals(listOf<Int?>(720), strategy.heights)
            assertTheVideoIsHeld()
        }
}
