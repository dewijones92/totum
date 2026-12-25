package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.StreamTee
import com.dewijones92.totum.domain.TeeOutcome
import com.dewijones92.totum.domain.TeeProgress
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class ACopyAtHomeComesBeforeAStreamTest {

    private val video = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A video", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")),
    )
    private val homeUrl = HttpUrl.of("https://home.test/fetch/files/abcdefghijk")
    private val used = mutableListOf<String>()

    private fun route(name: String) = DownloadStrategy { _, target, _ ->
        used += name
        flowOf(DownloadState.Downloaded(target.absolutePath, audioOnly = true))
    }

    private val stream = object : StreamTee {
        override fun canTee(itemId: String) = true

        override suspend fun complete(
            itemId: String,
            target: File,
            mayFetch: () -> Boolean,
            progress: TeeProgress,
        ): TeeOutcome {
            used += "stream"
            return TeeOutcome.Completed(bytes = 100, teeNetworkBytes = 0, streamNetworkBytes = 100)
        }
    }

    private suspend fun soundWith(copy: HomeCopy?): List<String> {
        used.clear()
        phoneDownloadRoutes({ copy }, route("home"), stream, route("web"))
            .download(video, File("/t"), audioOnly = true).toList()
        return used.toList()
    }

    @Test
    fun `a file the Pi has is copied from the Pi, though the same item streamed here`() = runTest {
        assertEquals(listOf("home"), soundWith(HomeCopy(homeUrl, audioOnly = true)))
    }

    @Test
    fun `with no copy at home the download is made from the stream`() = runTest {
        assertEquals(listOf("stream"), soundWith(null))
    }
}
