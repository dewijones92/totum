package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AdoptingAFileSentInTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val film = item("film")
    private val store = InMemoryDownloadStore()

    private fun item(id: String): PlayableItem =
        MediaItem(MediaItemId(id), SourceId("s"), "Film $id", publishedAt = null, duration = null).asPlayable()

    private class HeldFetch : DownloadStrategy {
        val ends = CompletableDeferred<Unit>()

        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> = flow {
            emit(DownloadState.Downloading(1, 2))
            ends.await()
            target.parentFile?.mkdirs()
            target.writeText("from the web")
            emit(DownloadState.Downloaded(target.path, audioOnly))
        }
    }

    private val fetch = HeldFetch()

    private fun TestScope.startedManager(onDownloaded: suspend (PlayableItem) -> Unit = {}) =
        DefaultDownloadManager(temp.root, store, fetch, this, onDownloaded).also { advanceUntilIdle() }

    private fun DefaultDownloadManager.arrives(text: String, of: PlayableItem = film): File =
        incomingFile(of.item.id).apply { writeText(text) }

    private suspend fun recorded(of: PlayableItem = film) = store.get(of.item.id) as DownloadState.Downloaded

    private suspend fun textOnDisk(of: PlayableItem = film) = File(recorded(of).localPath).readText()

    @Test
    fun `a file sent in becomes an ordinary finished download, announced like one`() = runTest {
        val filed = mutableListOf<String>()
        val manager = startedManager { filed += it.item.id.value }
        val told = mutableListOf<DownloadState>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            manager.events().collect { told += it.state }
        }

        val arrived = manager.arrives("the film")
        assertEquals(Adopted.STORED, manager.adopt(film, arrived, audioOnly = false))

        assertEquals("the film", textOnDisk())
        assertFalse(recorded().audioOnly)
        assertFalse("the arriving file was moved, not copied", arrived.exists())
        assertEquals(listOf(recorded()), told)
        assertEquals("filing hears of it as of any download", listOf("film"), filed)
    }

    @Test
    fun `a file for something being fetched right now is turned away, and the fetch still lands`() = runTest {
        val manager = startedManager()
        manager.download(film, audioOnly = false)
        advanceUntilIdle()

        val arrived = manager.arrives("the film")
        assertEquals(Adopted.BUSY, manager.adopt(film, arrived, audioOnly = false))
        assertFalse(arrived.exists())

        fetch.ends.complete(Unit)
        advanceUntilIdle()
        assertEquals("from the web", textOnDisk())
    }

    @Test
    fun `sound never replaces a full copy, a full copy replaces sound`() = runTest {
        val manager = startedManager()
        manager.adopt(film, manager.arrives("the sound"), audioOnly = true)
        assertEquals(Adopted.STORED, manager.adopt(film, manager.arrives("the film"), audioOnly = false))
        assertEquals("the film", textOnDisk())

        val sound = manager.arrives("the sound again")
        assertEquals(Adopted.FULLER_COPY_KEPT, manager.adopt(film, sound, audioOnly = true))

        assertFalse(sound.exists())
        assertEquals("the film", textOnDisk())
        assertFalse(recorded().audioOnly)
    }

    @Test
    fun `a replaced copy leaves one file, and another item's file is not touched`() = runTest {
        val other = item("other")
        val manager = startedManager()
        manager.adopt(other, manager.arrives("another film", other), audioOnly = false)
        manager.adopt(film, manager.arrives("first"), audioOnly = false)
        manager.adopt(film, manager.arrives("second"), audioOnly = false)

        assertEquals("second", textOnDisk())
        assertEquals("another film", textOnDisk(other))
        val media = temp.root.listFiles().orEmpty().filter { it.name.endsWith(".media") }
        assertEquals(media.map { it.name }.toString(), 2, media.size)
    }

    @Test
    fun `a half-arrived file from before a restart is cleared at start-up, finished ones are kept`() = runTest {
        val before = startedManager()
        before.adopt(film, before.arrives("the film"), audioOnly = false)
        val half = before.arrives("half of ano", item("other"))
        assertTrue(half.exists())

        startedManager()

        assertFalse(half.exists())
        assertEquals("the film", textOnDisk())
    }
}
