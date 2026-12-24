package com.dewijones92.totum.data.pictures

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.download.DefaultDownloadManager
import com.dewijones92.totum.data.download.DownloadStrategy
import com.dewijones92.totum.data.download.InMemoryDownloadStore
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class AFinishedDownloadsPictureIsSavedTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val picture = "https://pictures.example/episode.jpg"

    private val item = PlayableItem(
        MediaItem(
            id = MediaItemId("episode"),
            sourceId = SourceId("show"),
            title = "An episode",
            publishedAt = null,
            duration = null,
            thumbnailUrl = HttpUrl.of(picture),
        ),
        PlayHandle.Podcast(),
    )

    private class HeldDownload : DownloadStrategy {
        val ends = CompletableDeferred<Unit>()

        override fun download(item: PlayableItem, target: File, audioOnly: Boolean): Flow<DownloadState> = flow {
            target.parentFile?.mkdirs()
            target.writeText("half")
            emit(DownloadState.Downloading(1, 2))
            ends.await()
            target.writeText("the whole sound")
            emit(DownloadState.Downloaded(target.path, audioOnly = true))
        }
    }

    @Test
    fun `the download manager finishes a download and its picture is saved`() = runTest {
        val strategy = HeldDownload()
        val downloads = File(folder.root, "downloads")
        val manager = DefaultDownloadManager(downloads, InMemoryDownloadStore(), strategy, backgroundScope)
        val saved = SavedPictures(File(folder.root, "pictures"))
        val asked = mutableListOf<String>()
        val keeper = PictureKeeper(
            store = saved,
            source = PictureSource { url, _ ->
                asked += url
                PictureAnswer.Got(byteArrayOf(1))
            },
            failuresFile = File(folder.root, "failed-links.tsv"),
            prepared = { it },
            now = { testScheduler.currentTime },
        )
        val needs = manager.observeDownloaded().map { neededPictures(it, QueueSnapshot(), emptyMap()) }
        val online = PictureNetwork(online = true, metered = false, mobileAllowed = true)
        backgroundScope.launch { keeper.keepUp(needs, flowOf(online)) }

        backgroundScope.launch { manager.download(item, audioOnly = true) }
        advanceTimeBy(FIVE_SECONDS_MS)
        assertEquals("the download is still going", emptyList<String>(), asked)

        strategy.ends.complete(Unit)
        advanceTimeBy(FIVE_SECONDS_MS)
        assertEquals(listOf(picture), asked)
        assertNotNull(saved.find(picture))
    }

    private companion object {
        const val FIVE_SECONDS_MS = 5_000L
    }
}
