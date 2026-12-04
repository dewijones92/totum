package com.dewijones92.totum.downloads

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DefaultDownloadManager
import com.dewijones92.totum.data.download.DownloadLocks
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.InMemoryDownloadLocks
import com.dewijones92.totum.data.download.JsonDownloadStore
import com.dewijones92.totum.data.download.LockingDownloadManager
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.settings.DownloadChoice
import com.dewijones92.totum.settings.DownloadPlace
import com.dewijones92.totum.settings.InMemoryAppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadAgainAtAnotherHeightTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val video = MediaItem(
        id = MediaItemId("peppa"),
        sourceId = SourceId("peppa"),
        title = "Peppa",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://www.youtube.com/watch?v=peppa"),
    )
    private val playable = PlayableItem(video, PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=peppa")))

    private class Heights : DownloadStrategy {
        val asked = mutableListOf<Int?>()

        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> =
            download(item, target, audioOnly, null)

        override fun download(
            item: PlayableItem,
            target: File,
            audioOnly: Boolean,
            maxHeight: Int?,
        ): Flow<DownloadState> {
            asked += maxHeight
            target.parentFile?.mkdirs()
            target.writeText("video at ${maxHeight ?: "best"}")
            return flowOf(DownloadState.Downloaded(target.path, audioOnly = audioOnly, height = maxHeight))
        }
    }

    private class Rig(scope: CoroutineScope, temp: TemporaryFolder, locks: DownloadLocks) {
        val strategy = Heights()
        val manager = LockingDownloadManager(
            DefaultDownloadManager(
                temp.newFolder(),
                JsonDownloadStore(File(temp.root, "downloads.json")),
                strategy,
                scope
            ),
            locks,
        )
        val prefs = InMemoryAppPreferences()
        val chooser = DownloadChooser(prefs, manager, scope)
        val asked = mutableListOf<DownloadChooser.Ask>()
    }

    private fun TestScope.drain() {
        repeat(DRAIN_ROUNDS) {
            runCurrent()
            Thread.sleep(SETTLE_PAUSE_MS)
        }
    }

    private suspend fun TestScope.settle(until: suspend () -> Boolean): Boolean {
        repeat(SETTLE_TRIES) {
            runCurrent()
            if (until()) return true
            Thread.sleep(SETTLE_PAUSE_MS)
        }
        return false
    }

    @Test
    fun `download again at another height fetches it, where it used to do nothing`() = runTest {
        val rig = Rig(backgroundScope, temp, InMemoryDownloadLocks())
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { rig.chooser.asks.collect { rig.asked += it } }
        rig.manager.download(playable, audioOnly = false, maxHeight = 360)
        rig.manager.observe(video.id).first { it is DownloadState.Downloaded }
        drain()
        assertEquals(listOf<Int?>(360), rig.strategy.asked)

        rig.chooser.request(video, askAnyway = true)
        assertTrue("the chooser asked", settle { rig.asked.isNotEmpty() })
        rig.chooser.choose(rig.asked.single(), DownloadChoice.Video(720), DownloadPlace.PHONE, remember = false)
        settle { rig.strategy.asked.size >= 2 }

        assertEquals("the second ask reached the engine at 720p", listOf<Int?>(360, 720), rig.strategy.asked)
        settle { (rig.manager.observe(video.id).first() as? DownloadState.Downloaded)?.height == 720 }
        val copy = rig.manager.observe(video.id).first() as DownloadState.Downloaded
        assertTrue("the held copy is now the 720p one: $copy", copy.height == 720)
    }

    @Test
    fun `a locked copy is not replaced by download again, the lock is asked about instead`() = runTest {
        val locks = InMemoryDownloadLocks()
        val rig = Rig(backgroundScope, temp, locks)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { rig.chooser.asks.collect { rig.asked += it } }
        rig.manager.download(playable, audioOnly = false, maxHeight = 360)
        rig.manager.observe(video.id).first { it is DownloadState.Downloaded }
        drain()
        locks.set(video.id, true)
        val refusals = mutableListOf<Any>()
        backgroundScope.launch(
            UnconfinedTestDispatcher(testScheduler)
        ) { rig.manager.refusals.collect { refusals += it } }

        rig.chooser.request(video, askAnyway = true)
        assertTrue("the chooser asked", settle { rig.asked.isNotEmpty() })
        rig.chooser.choose(rig.asked.single(), DownloadChoice.Video(720), DownloadPlace.PHONE, remember = false)
        settle { refusals.isNotEmpty() }

        assertEquals(listOf<Int?>(360), rig.strategy.asked)
        assertEquals(1, refusals.size)
    }

    private companion object {
        const val DRAIN_ROUNDS = 10
        const val SETTLE_TRIES = 300
        const val SETTLE_PAUSE_MS = 10L
    }
}
