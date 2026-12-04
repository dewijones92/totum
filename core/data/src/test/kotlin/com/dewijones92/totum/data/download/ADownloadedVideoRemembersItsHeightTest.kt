package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.asPlayable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ADownloadedVideoRemembersItsHeightTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val item = MediaItem(
        id = MediaItemId("vid-1"),
        sourceId = SourceId("feed-1"),
        title = "A video",
        publishedAt = null,
        duration = null,
        mediaUrl = HttpUrl.of("https://cdn.example.com/v.mp4"),
    )

    private val store = InMemoryDownloadStore()
    private val probed = mutableListOf<File>()

    private fun manager(
        scope: kotlinx.coroutines.CoroutineScope,
        heightOf: suspend (File) -> Int?,
    ) = DefaultDownloadManager(
        tempFolder.root,
        store,
        DownloadStrategy { _, target, audioOnly -> flowOf(DownloadState.Downloaded(target.absolutePath, audioOnly)) },
        scope,
        heightOf = { file ->
            probed += file
            heightOf(file)
        },
    )

    private suspend fun landed(): DownloadState.Downloaded =
        store.observeAll().map { it[item.id] }.first { it is DownloadState.Downloaded } as DownloadState.Downloaded

    @Test
    fun `a finished video is measured and its height is what is stored`() = runTest {
        manager(backgroundScope) { 720 }.download(item.asPlayable(), audioOnly = false)

        assertEquals(720, landed().height)
    }

    @Test
    fun `a finished sound-only copy is never measured, so it never claims a picture`() = runTest {
        manager(backgroundScope) { 1080 }.download(item.asPlayable(), audioOnly = true)

        assertNull(landed().height)
        assertEquals(emptyList<File>(), probed)
    }

    @Test
    fun `a probe that finds nothing leaves the height unknown and the download landed`() = runTest {
        manager(backgroundScope) { null }.download(item.asPlayable(), audioOnly = false)

        assertNull(landed().height)
    }

    @Test
    fun `a probe that throws leaves the height unknown and the download landed`() = runTest {
        manager(backgroundScope) { error("ffprobe fell over") }.download(item.asPlayable(), audioOnly = false)

        assertNull(landed().height)
    }
}
