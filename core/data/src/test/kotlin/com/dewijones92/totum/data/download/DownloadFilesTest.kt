package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadFilesTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private lateinit var folder: File

    private val store = InMemoryDownloadStore()
    private val mine = MediaItemId("mine")
    private val other = MediaItemId("other")
    private val askedFor = mutableListOf<File>()
    private var allowed = true

    private lateinit var files: DownloadFiles

    @Before
    fun makeTheFolder() {
        folder = temp.newFolder("downloads")
        files = DownloadFiles(folder, store) { _, file ->
            askedFor += file
            allowed
        }
    }

    private fun written(file: File): File = file.apply { writeText("bytes") }

    private suspend fun recorded(id: MediaItemId, file: File) {
        val item = MediaItem(id, SourceId("feed"), "Title", publishedAt = null, duration = null).asPlayable()
        store.put(item, DownloadState.Downloaded(file.path), audioOnly = false)
    }

    @Test
    fun `a file another item still claims is not deleted, whatever the rule would say`() = runTest {
        val shared = written(File(folder, "shared.media"))
        recorded(mine, shared)
        recorded(other, shared)

        files.deleteIfOurs(mine, shared)

        assertTrue(shared.exists())
        assertEquals("the rule was not even asked", emptyList<File>(), askedFor)
    }

    @Test
    fun `who claims a file is read at the moment of the delete`() = runTest {
        val shared = written(File(folder, "shared.media"))
        recorded(mine, shared)

        recorded(other, shared)
        files.deleteIfOurs(mine, shared)
        assertTrue("claimed after this class was made", shared.exists())

        store.remove(other)
        files.deleteIfOurs(mine, shared)
        assertFalse("nobody else claims it any more", shared.exists())
    }

    @Test
    fun `a file the rule keeps is not deleted, inside the folder, outside it or through a way up`() = runTest {
        allowed = false
        val inside = written(File(folder, "one.media"))
        val outside = written(temp.newFile("outside.media"))
        val climbing = File(folder, "../outside.media")

        listOf(inside, outside, climbing).forEach { files.deleteIfOurs(mine, it) }

        assertTrue(inside.exists())
        assertTrue(outside.exists())
        assertEquals("each was asked about, by the path it was given", listOf(inside, outside, climbing), askedFor)
    }

    @Test
    fun `the leftovers are the item's own names in the folder and nothing else that lies there`() = runTest {
        written(File(folder, "holiday.media"))
        written(File(folder, DownloadFileNames.current(other)))

        val names = files.leftoversOf(mine).map { it.name }

        val own = listOf(
            DownloadFileNames.current(mine),
            DownloadFileNames.currentUpgrade(mine),
            DownloadFileNames.legacy(mine),
            DownloadFileNames.legacyUpgrade(mine),
        )
        assertEquals(own, names)
        assertTrue(files.leftoversOf(mine).all { it.parentFile == folder })
    }

    @Test
    fun `a leftover name another item's record holds is left alone, and is one again when the record goes`() = runTest {
        val sharedName = DownloadFileNames.legacy(mine)
        recorded(other, written(File(folder, sharedName)))

        assertFalse(sharedName in files.leftoversOf(mine).map { it.name })

        store.remove(other)
        assertTrue(sharedName in files.leftoversOf(mine).map { it.name })
    }

    @Test
    fun `an id that looks like a way out of the folder still gets names inside it`() = runTest {
        val sly = MediaItemId("../../outside")

        val all = files.leftoversOf(sly) + files.finalFile(sly, held = null)

        assertTrue(all.toString(), all.all { it.canonicalFile.parentFile == folder.canonicalFile })
    }

    @Test
    fun `a new copy lands on the held one only when that is a finished file of ours in the folder`() {
        val fresh = File(folder, DownloadFileNames.current(mine))
        val held = File(folder, "123.media")
        val notOurs = listOf(
            File(temp.root, "outside.media"),
            File(folder, "../outside.media"),
            File(folder, "holiday.mp4"),
            File(folder, DownloadFileNames.currentUpgrade(mine)),
        )

        assertEquals(held, files.finalFile(mine, DownloadState.Downloaded(held.path)))
        assertEquals(fresh, files.finalFile(mine, held = null))
        notOurs.forEach {
            assertEquals(it.path, fresh, files.finalFile(mine, DownloadState.Downloaded(it.path)))
        }
    }
}
