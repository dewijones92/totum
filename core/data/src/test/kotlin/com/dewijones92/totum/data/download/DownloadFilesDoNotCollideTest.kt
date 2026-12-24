package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class DownloadFilesDoNotCollideTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val first = item("Aa")
    private val second = item("BB")

    private fun item(id: String) = MediaItem(
        id = MediaItemId(id),
        sourceId = SourceId("feed"),
        title = "Title $id",
        publishedAt = null,
        duration = null,
    ).asPlayable()

    private val store = InMemoryDownloadStore()

    private val writesItsOwnId = DownloadStrategy { item, target, audioOnly ->
        flow {
            target.parentFile?.mkdirs()
            target.writeText(item.item.id.value)
            emit(DownloadState.Downloaded(target.path, audioOnly))
        }
    }

    private fun legacyName(id: String) = "${id.hashCode().toUInt()}.media"

    private suspend fun fileOf(id: MediaItemId) = File((store.get(id) as DownloadState.Downloaded).localPath)

    @Test
    fun `the two ids really do share a hash code, which is what the old name was made from`() {
        assertEquals("Aa".hashCode(), "BB".hashCode())
        assertEquals(legacyName("Aa"), legacyName("BB"))
    }

    @Test
    fun `two items whose ids hash alike are fetched into two different files`() = runTest {
        val manager = DefaultDownloadManager(temp.root, store, writesItsOwnId, this)

        manager.download(first)
        manager.download(second)
        advanceUntilIdle()

        assertNotEquals("both items were given one file", fileOf(first.item.id), fileOf(second.item.id))
        assertEquals("Aa", fileOf(first.item.id).readText())
        assertEquals("BB", fileOf(second.item.id).readText())
    }

    @Test
    fun `deleting one of two items whose ids hash alike leaves the other one's file`() = runTest {
        val manager = DefaultDownloadManager(temp.root, store, writesItsOwnId, this)
        manager.download(first)
        manager.download(second)
        advanceUntilIdle()
        val kept = fileOf(second.item.id)

        manager.delete(first.item.id)

        assertTrue("the other item's file went with it", kept.exists())
        assertEquals("BB", kept.readText())
        assertEquals(DownloadState.NotDownloaded, store.get(first.item.id))
        assertTrue(store.get(second.item.id) is DownloadState.Downloaded)
    }

    @Test
    fun `a copy made before the change keeps its old name, is found, and is deleted`() = runTest {
        val old = temp.newFile(legacyName("ep-1")).apply { writeText("an old copy") }
        store.put(item("ep-1"), DownloadState.Downloaded(old.absolutePath), audioOnly = false)
        val manager = DefaultDownloadManager(temp.root, store, writesItsOwnId, this)

        assertEquals(old.absolutePath, fileOf(MediaItemId("ep-1")).absolutePath)
        manager.delete(MediaItemId("ep-1"))

        assertFalse("the old copy was left on the disk", old.exists())
        assertEquals(DownloadState.NotDownloaded, store.get(MediaItemId("ep-1")))
    }

    @Test
    fun `replacing a copy made before the change lands at its old path and leaves nothing behind`() = runTest {
        val old = temp.newFile(legacyName("ep-1")).apply { writeText("an old sound copy") }
        store.put(item("ep-1"), DownloadState.Downloaded(old.absolutePath, audioOnly = true), audioOnly = true)
        val manager = DefaultDownloadManager(temp.root, store, writesItsOwnId, this)

        manager.replace(item("ep-1"), audioOnly = false)
        advanceUntilIdle()

        val now = fileOf(MediaItemId("ep-1"))
        assertEquals(old.absolutePath, now.absolutePath)
        assertEquals("ep-1", now.readText())
        val stray = temp.root.listFiles().orEmpty().map { it.name }.filter { it.endsWith(".media") } - old.name
        assertEquals("files left over: $stray", emptyList<String>(), stray)
    }

    @Test
    fun `deleting an item does not remove an old file that another item's record still points at`() = runTest {
        val shared = temp.newFile(legacyName("Aa")).apply { writeText("whichever copy won") }
        store.put(first, DownloadState.Downloaded(shared.absolutePath), audioOnly = false)
        store.put(second, DownloadState.Downloaded(shared.absolutePath), audioOnly = false)
        val manager = DefaultDownloadManager(temp.root, store, writesItsOwnId, this)

        manager.delete(first.item.id)

        assertTrue("the other item still plays from this file", shared.exists())
        assertEquals(DownloadState.NotDownloaded, store.get(first.item.id))
        assertEquals(DownloadState.Downloaded(shared.absolutePath), store.get(second.item.id))
    }

    @Test
    fun `a file outside the download folder is left to the owner check even when another record points at it`() =
        runTest {
            val library = temp.newFolder("library")
            val held = File(library, "film.mkv").apply { writeText("film bytes") }
            store.put(first, DownloadState.Downloaded(held.absolutePath), audioOnly = false)
            store.put(second, DownloadState.Downloaded(held.absolutePath), audioOnly = false)
            val manager = DefaultDownloadManager(
                temp.root,
                store,
                writesItsOwnId,
                this,
                mayDelete = { id, _ -> id == first.item.id },
            )

            manager.delete(first.item.id)

            assertFalse("the owner's delete left the file behind", held.exists())
        }

    @Test
    fun `an old part-fetched file with no record is cleared by a delete unless another item's record owns it`() =
        runTest {
            val orphan = File(temp.root, legacyName("ep-1")).apply { writeText("half") }
            val orphanPart = File("${orphan.path}.part").apply { writeText("half") }
            val orphanOrigin = File("${orphanPart.path}.origin").apply { writeText("8\n") }
            val owned = File(temp.root, legacyName("Aa")).apply { writeText("owned by Aa") }
            store.put(first, DownloadState.Downloaded(owned.absolutePath), audioOnly = false)
            val manager = DefaultDownloadManager(temp.root, store, writesItsOwnId, this)

            manager.delete(MediaItemId("ep-1"))
            manager.delete(second.item.id)

            assertFalse(orphan.exists())
            assertFalse(orphanPart.exists())
            assertFalse(orphanOrigin.exists())
            assertTrue("deleting BB removed the file Aa's record points at", owned.exists())
        }
}
