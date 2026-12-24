package com.dewijones92.totum.data.download

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AFileThatChangesMidDownloadIsFetchedWholeTest {

    @get:Rule
    val folder: TemporaryFolder = TemporaryFolder()

    private val server = MockWebServer()

    @Before fun setUp() = server.start()

    @After fun tearDown() = server.close()

    @Test
    fun `an episode replaced while its download was interrupted ends up as the whole new file`() = runTest {
        val newFile = "n".repeat(500_000)
        val asked = mutableListOf<String?>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val range = request.headers["Range"]
                asked += range
                val from = range?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
                return when {
                    asked.size == 1 ->
                        MockResponse.Builder().code(200).body("o".repeat(300_000))
                            .setHeader("Content-Length", "999999")
                            .onResponseBody(SocketEffect.CloseSocket()).build()
                    from != null ->
                        MockResponse.Builder().code(206).body(newFile.drop(from))
                            .setHeader("Content-Range", "bytes $from-499999/500000").build()
                    else -> MockResponse.Builder().code(200).body(newFile).build()
                }
            }
        }
        val store = InMemoryDownloadStore()
        val scope = CoroutineScope(UnconfinedTestDispatcher(testScheduler) + Job())
        val item = MediaItem(
            id = MediaItemId("ep-1"),
            sourceId = SourceId("a-feed"),
            title = "an episode",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of(server.url("/ep1.mp3").toString()),
        )

        DefaultDownloadManager(folder.root, store, HttpDownloadStrategy(OkHttpClient()), scope).download(item)
        val landed = store.observeAll().map { it[item.id] }.first { it is DownloadState.Downloaded }

        val saved = File((landed as DownloadState.Downloaded).localPath).readText()
        assertEquals("bytes of the old file were kept", 0, saved.count { it == 'o' })
        assertEquals(newFile.length, saved.length)
        assertEquals("whole, the rest, then whole again", listOf(true, false, true), asked.map { it == null })
        assertEquals(
            "nothing is left beside it",
            emptyList<String>(),
            folder.root.list().orEmpty().filter { ".part" in it },
        )
        scope.cancel()
    }
}
