package com.dewijones92.totum.ytdlp

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class InteractiveFirstDelegationTest {

    private val url = HttpUrl.of("https://www.youtube.com/watch?v=known")

    private class RecordingEngine : YtDlpEngine {
        val calls = mutableListOf<String>()
        val state = EngineState.UNKNOWN.copy(warm = true, solves = 4)
        val warmth = PlayerWarmth(ok = true, alreadyHeld = true, tookMs = 9)

        override suspend fun versions(): EngineVersions = EngineVersions(
            "recorded",
            "3.12"
        ).also { calls += "versions" }
        override suspend fun extract(url: HttpUrl): ExtractionResult =
            ExtractionResult.Failure.UnsupportedUrl(url).also { calls += "extract" }
        override suspend fun searchVideos(query: String, maxResults: Int) =
            VideoSearchResult.Success(emptyList()).also { calls += "search $query $maxResults" }
        override suspend fun fetchChannel(url: HttpUrl, maxVideos: Int) =
            ChannelResult.Failure.NotAChannel(url).also { calls += "channel $maxVideos" }
        override suspend fun solveN(challenges: List<String>, playerUrl: String): Map<String, String> =
            mapOf(challenges.first() to "n").also { calls += "solveN $playerUrl" }
        override suspend fun solveSignatures(challenges: List<String>, playerUrl: String): Map<String, String> =
            mapOf(challenges.first() to "sig").also { calls += "solveSignatures $playerUrl" }
        override suspend fun mergeStreams(video: File, audio: File, output: File): String? =
            "merge said no".also { calls += "merge ${output.name}" }
        override suspend fun warmUp() {
            calls += "warmUp"
        }
        override suspend fun warmPlayer(
            playerUrl: String
        ): PlayerWarmth = warmth.also { calls += "warmPlayer $playerUrl" }
        override suspend fun engineState(): EngineState = state.also { calls += "engineState" }
        override fun download(request: DownloadRequest) = kotlinx.coroutines.flow.emptyFlow<DownloadEvent>()
    }

    @Test
    fun `every call on the wrapper reaches the real engine with its arguments and returns its answer`() = runTest {
        val real = RecordingEngine()
        val engine = InteractiveFirstEngine(real)
        val none = File("/tmp/none")

        assertEquals("recorded", engine.versions().ytDlp)
        assertTrue(engine.extract(url) is ExtractionResult.Failure.UnsupportedUrl)
        assertEquals(VideoSearchResult.Success(emptyList()), engine.searchVideos("cats", 5))
        assertEquals(ChannelResult.Failure.NotAChannel(url), engine.fetchChannel(url, 7))
        assertEquals(mapOf("c" to "n"), engine.solveN(listOf("c"), "https://p/base.js"))
        assertEquals(mapOf("c" to "sig"), engine.solveSignatures(listOf("c"), "https://p/base.js"))
        assertEquals("merge said no", engine.mergeStreams(none, none, File("/tmp/out.mkv")))
        engine.warmUp()
        assertSame(real.warmth, engine.warmPlayer("https://p/base.js"))
        assertSame(real.state, engine.engineState())

        assertEquals(
            listOf(
                "versions",
                "extract",
                "search cats 5",
                "channel 7",
                "solveN https://p/base.js",
                "solveSignatures https://p/base.js",
                "merge out.mkv",
                "warmUp",
                "warmPlayer https://p/base.js",
                "engineState",
            ),
            real.calls,
        )
    }

    @Test
    fun `search and channel lookups on the fake still go through the wrapper's gate and come back whole`() = runTest {
        val real = FakeYtDlpEngine()
        val entry = FakeYtDlpEngine.sampleSearchEntry()
        real.registerSearch("cats", listOf(entry))
        val engine = InteractiveFirstEngine(real)

        assertEquals(VideoSearchResult.Success(listOf(entry)), engine.searchVideos("cats", 10))
        assertEquals("fake", engine.versions().ytDlp)
    }
}
