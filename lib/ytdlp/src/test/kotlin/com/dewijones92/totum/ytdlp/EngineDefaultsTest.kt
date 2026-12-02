package com.dewijones92.totum.ytdlp

import com.dewijones92.totum.common.HttpUrl
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EngineDefaultsTest {

    private class BareEngine : YtDlpEngine {
        override suspend fun versions() = EngineVersions("bare", "bare")
        override suspend fun extract(url: HttpUrl): ExtractionResult = ExtractionResult.Failure.UnsupportedUrl(url)
        override suspend fun searchVideos(query: String, maxResults: Int) = VideoSearchResult.Success(emptyList())
        override suspend fun fetchChannel(url: HttpUrl, maxVideos: Int) = ChannelResult.Failure.NotAChannel(url)
        override suspend fun solveN(challenges: List<String>, playerUrl: String) = emptyMap<String, String>()
        override suspend fun warmUp() = Unit
        override fun download(request: DownloadRequest): Flow<DownloadEvent> = emptyFlow()
    }

    @Test
    fun `an engine that implements only the basics cannot solve signatures, merge, warm a player or report state`() =
        runTest {
            val engine = BareEngine()
            val somewhere = File("/tmp/none")

            assertEquals(emptyMap<String, String>(), engine.solveSignatures(listOf("s"), "https://p/base.js"))
            assertEquals("this engine has no ffmpeg", engine.mergeStreams(somewhere, somewhere, somewhere))
            assertEquals(PlayerWarmth.unsupported(), engine.warmPlayer("https://p/base.js"))
            assertEquals(EngineState.UNKNOWN, engine.engineState())
        }

    @Test
    fun `an unsupported warm-up says so and is not ok`() {
        val warmth = PlayerWarmth.unsupported()

        assertFalse(warmth.ok)
        assertFalse(warmth.alreadyHeld)
        assertEquals(0L, warmth.tookMs)
        assertEquals("this engine cannot warm a player", warmth.detail)
    }

    @Test
    fun `an unknown state is cold in every respect`() {
        val unknown = EngineState.UNKNOWN

        assertFalse(unknown.warm)
        assertFalse(unknown.solverReady)
        assertFalse(unknown.solverPlayerCache)
        assertFalse(unknown.sharedPlayerCaches)
        assertFalse(unknown.networkShared)
        assertEquals(0, unknown.playerFetches)
        assertEquals(0, unknown.playerParses)
        assertEquals(0, unknown.solves)
        assertTrue(unknown.preprocessedPlayers.isEmpty())
    }

    @Test
    fun `describe names every field a contract failure needs, in words`() {
        val state = EngineState(
            warm = true,
            solverReady = true,
            solverPlayerCache = true,
            sharedPlayerCaches = false,
            networkShared = true,
            playerFetches = 2,
            playerParses = 3,
            solves = 5,
            preprocessedPlayers = listOf("https://p/a.js", "https://p/b.js"),
        )

        assertEquals(
            "warm=true solverReady=true solverPlayerCache=on sharedPlayerCaches=false networkShared=true " +
                "playerFetches=2 playerParses=3 solves=5 preprocessedPlayers=2",
            state.describe(),
        )
        assertTrue(EngineState.UNKNOWN.describe().contains("solverPlayerCache=off"))
    }

    @Test
    fun `a download progress fraction is the share downloaded, and absent without a total`() {
        assertEquals(0.25, DownloadEvent.Progress(25, 100, etaSeconds = 3).fraction)
        assertNull(DownloadEvent.Progress(25, null, etaSeconds = null).fraction)
        assertNull(DownloadEvent.Progress(0, 0, etaSeconds = null).fraction)
        assertNotNull(DownloadEvent.Progress(100, 100, etaSeconds = 0).fraction)
    }
}
