package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AFinishedCopyListedForTheLibraryKnowsItsHeightTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val video = PlayableItem(
        MediaItem(
            MediaItemId("vid-1"),
            SourceId("feed"),
            "A video",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://cdn.example.com/v.mp4"),
        ),
        PlayHandle.Podcast(),
    )

    @Test
    fun `the Library's list of finished copies carries the height each was measured at`() = runTest {
        val store = JsonDownloadStore(tempFolder.newFile())
        store.put(video, DownloadState.Downloaded("/d/v.media", audioOnly = false, height = 720), audioOnly = false)

        val listed = store.observeDownloaded().first().single()

        assertEquals(720, listed.height)
    }

    @Test
    fun `a sound-only copy lists no height`() = runTest {
        val store = JsonDownloadStore(tempFolder.newFile())
        store.put(video, DownloadState.Downloaded("/d/v.media", audioOnly = true), audioOnly = true)

        assertNull(store.observeDownloaded().first().single().height)
    }
}
