package com.dewijones92.totum.data.download

import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AFileMovedWhileItIsDeletedTest {

    @get:Rule
    val temp: TemporaryFolder = TemporaryFolder()

    private val film = MediaItem(
        id = MediaItemId("torrent:film:1"),
        sourceId = SourceId("feed"),
        title = "A Made Up Film",
        publishedAt = null,
        duration = null,
    ).asPlayable()

    @Test
    fun `a film that was filed between the two halves of a delete goes from its new place`() = runTest {
        val downloads = temp.newFolder("downloads")
        val filed = File(temp.newFolder("movies"), "A Made Up Film (2026).mkv")
        val fetched = File(downloads, "film.media")
        val list = JsonDownloadStore(File(temp.root, "downloads.json"))
        list.put(film, DownloadState.Downloaded(fetched.path), audioOnly = false)
        filed.writeText("the film")
        val movedMeanwhile = object : DownloadStore by list {
            override suspend fun remove(id: MediaItemId): DownloadState {
                list.relocate(id, filed.path)
                return list.remove(id)
            }
        }
        val manager = DefaultDownloadManager(downloads, movedMeanwhile, { _, _, _ -> emptyFlow() }, this)

        manager.delete(film.item.id)

        assertFalse("the film stayed with no record of it", filed.exists())
        assertEquals(DownloadState.NotDownloaded, list.get(film.item.id))
    }
}
