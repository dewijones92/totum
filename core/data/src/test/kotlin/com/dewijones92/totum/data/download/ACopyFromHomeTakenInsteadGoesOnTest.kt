package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.HomeCopy
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ACopyFromHomeTakenInsteadGoesOnTest {

    @get:Rule
    val folder: TemporaryFolder = TemporaryFolder()

    private val server = MockWebServer()

    @Before fun setUp() = server.start()

    @After fun tearDown() = server.close()

    private val video = PlayableItem(
        MediaItem(MediaItemId("abcdefghijk"), SourceId("s"), "A video", publishedAt = null, duration = null),
        PlayHandle.Video(HttpUrl.of("https://www.youtube.com/watch?v=abcdefghijk")),
    )
    private val askedElsewhere = mutableListOf<PlayableItem>()

    private fun target() = File(folder.root, "video.media")

    private suspend fun attempt(maxHeight: Int): DownloadState {
        val home = HomeCopy(HttpUrl.of(server.url("/video").toString()), audioOnly = false, height = 2160)
        val refusing = DownloadStrategy { item, _, _ ->
            askedElsewhere += item
            flowOf(DownloadState.Failed("ERROR: Video unavailable"))
        }
        return HomeCopyFirst({ home }, HttpDownloadStrategy(OkHttpClient()), refusing)
            .download(video, target(), audioOnly = false, maxHeight = maxHeight)
            .toList()
            .last()
    }

    private fun piece(code: Int, letter: String, range: String) = MockResponse.Builder()
        .code(code)
        .body(letter.repeat(HALF))
        .setHeader("Content-Range", range)
        .build()

    private fun firstHalf() = piece(200, "a", "bytes 0-${HALF - 1}/${2 * HALF}")

    private fun secondHalf() = piece(206, "b", "bytes $HALF-${2 * HALF - 1}/${2 * HALF}")

    @Test
    fun `the next attempt goes on from the bytes already copied, and asks nobody else again`() = runTest {
        server.enqueue(firstHalf())
        server.enqueue(secondHalf())

        assertTrue(attempt(1080) is DownloadState.Failed)
        val second = attempt(1080)

        assertTrue("$second", second is DownloadState.Downloaded)
        assertEquals(1, askedElsewhere.size)
        server.takeRequest()
        assertEquals("bytes=$HALF-", server.takeRequest().headers["Range"])
        assertEquals("a".repeat(HALF) + "b".repeat(HALF), target().readText())
        assertEquals("nothing is left beside it", listOf("video.media"), folder.root.list().orEmpty().toList())
    }

    @Test
    fun `another height asked for looks elsewhere again first`() = runTest {
        server.enqueue(firstHalf())
        server.enqueue(firstHalf())

        attempt(1080)
        attempt(720)

        assertEquals(2, askedElsewhere.size)
    }

    private companion object {
        const val HALF = 300_000
    }
}
