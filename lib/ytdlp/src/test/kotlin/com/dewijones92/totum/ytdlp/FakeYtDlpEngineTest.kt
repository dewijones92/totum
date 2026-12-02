package com.dewijones92.totum.ytdlp

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FakeYtDlpEngineTest {

    private val engine = FakeYtDlpEngine()
    private val knownUrl = HttpUrl.of("https://example.com/watch?v=known")

    @Test
    fun `extract returns registered metadata`() = runTest {
        val metadata = FakeYtDlpEngine.sampleMetadata()
        engine.registerMedia(knownUrl, metadata)

        assertEquals(ExtractionResult.Success(metadata), engine.extract(knownUrl))
    }

    @Test
    fun `extract reports unsupported url as a value`() = runTest {
        val unknown = HttpUrl.of("https://example.com/unknown")

        assertEquals(ExtractionResult.Failure.UnsupportedUrl(unknown), engine.extract(unknown))
    }

    @Test
    fun `search returns registered entries capped at maxResults`() = runTest {
        engine.registerSearch(
            "cats",
            listOf(FakeYtDlpEngine.sampleSearchEntry("a"), FakeYtDlpEngine.sampleSearchEntry("b"))
        )

        val result = engine.searchVideos("cats", maxResults = 1) as VideoSearchResult.Success
        assertEquals(1, result.entries.size)
        assertTrue((engine.searchVideos("dogs", 5) as VideoSearchResult.Success).entries.isEmpty())
    }

    @Test
    fun `fetchChannel returns a registered channel, else NotAChannel`() = runTest {
        val channelUrl = HttpUrl.of("https://www.youtube.com/@chan")
        engine.registerChannel(
            channelUrl,
            ChannelResult.Success("UC1", "Chan", listOf(FakeYtDlpEngine.sampleSearchEntry("v1"))),
        )

        val ok = engine.fetchChannel(channelUrl, maxVideos = 5) as ChannelResult.Success
        assertEquals("Chan", ok.title)
        assertEquals(1, ok.videos.size)

        val missing = HttpUrl.of("https://www.youtube.com/@nope")
        assertTrue(engine.fetchChannel(missing, 5) is ChannelResult.Failure.NotAChannel)
    }

    @Test
    fun `download emits started then monotonic progress then completed`() = runTest {
        engine.registerMedia(knownUrl, FakeYtDlpEngine.sampleMetadata())

        val events = engine.download(DownloadRequest(knownUrl, File("/tmp"))).toList()

        assertTrue(events.first() is DownloadEvent.Started)
        assertTrue(events.last() is DownloadEvent.Completed)
        val progress = events.filterIsInstance<DownloadEvent.Progress>()
        assertTrue(progress.isNotEmpty())
        assertEquals(progress.map { it.bytesDownloaded }.sorted(), progress.map { it.bytesDownloaded })
        assertEquals(1.0, progress.last().fraction)
    }

    @Test
    fun `download of unknown url fails without progress`() = runTest {
        val unknown = HttpUrl.of("https://example.com/unknown")

        val events = engine.download(DownloadRequest(unknown, File("/tmp"))).toList()

        assertTrue(events.first() is DownloadEvent.Started)
        assertTrue(events.last() is DownloadEvent.Failed)
        assertTrue(events.filterIsInstance<DownloadEvent.Progress>().isEmpty())
    }

    @Test
    fun `extract counts every call, found or not`() = runTest {
        engine.registerMedia(knownUrl, FakeYtDlpEngine.sampleMetadata())

        engine.extract(knownUrl)
        engine.extract(HttpUrl.of("https://example.com/unknown"))

        assertEquals(2, engine.extractCalls)
    }

    @Test
    fun `warming a player is recorded and answers with the configured outcome`() = runTest {
        val warmed = engine.warmPlayer("https://p/base.js")
        engine.warmPlayerOk = false
        val refused = engine.warmPlayer("https://p/other.js")

        assertTrue(warmed.ok)
        assertEquals(false, refused.ok)
        assertEquals(listOf("https://p/base.js", "https://p/other.js"), engine.warmedPlayers)
    }

    @Test
    fun `versions say fake, so a report can never mistake it for the real engine`() = runTest {
        assertEquals(EngineVersions(ytDlp = "fake", python = "fake"), engine.versions())
    }

    @Test
    fun `solved n and signatures answer only for the challenges asked, absent otherwise`() = runTest {
        engine.solvedN = mapOf("a" to "A", "b" to "B")
        engine.solvedSignatures = mapOf("s" to "S", "t" to "T")

        assertEquals(mapOf("a" to "A"), engine.solveN(listOf("a", "zzz"), "https://p/base.js"))
        assertEquals(mapOf("t" to "T"), engine.solveSignatures(listOf("t"), "https://p/base.js"))
        assertEquals(emptyMap<String, String>(), engine.solveN(listOf("zzz"), "https://p/base.js"))
    }

    @Test
    fun `the last download request is remembered, so a test can assert the format asked for`() = runTest {
        val request = DownloadRequest(knownUrl, File("/tmp"), formatId = "140")

        engine.download(request).toList()

        assertEquals(request, engine.lastRequest)
    }
}
