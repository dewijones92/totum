package com.dewijones92.totum.video

import com.dewijones92.totum.innertube.auth.AccessToken
import com.dewijones92.totum.innertube.auth.OAuthTokens
import com.dewijones92.totum.innertube.auth.RefreshToken
import com.dewijones92.totum.innertube.auth.YouTubeAccount
import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import com.dewijones92.totum.innertube.browse.InnerTubeClient
import com.dewijones92.totum.innertube.player.HttpSignatureTimestampSource
import com.dewijones92.totum.innertube.player.NSolver
import com.dewijones92.totum.innertube.player.PlayerResult
import com.dewijones92.totum.innertube.player.SignatureSolver
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

class TheSignedInSolveStartsWithTheTvPlayerTest {

    private val server = MockWebServer()
    private val asked = mutableListOf<String>()

    @Before fun setUp() = server.start()

    @After fun tearDown() = server.close()

    private val tvScript = "https://www.youtube.com/s/player/abcdef12/tv-player-ias.vflset/tv-player-ias.js"
    private val webScript = "https://www.youtube.com/s/player/abcdef12/player_ias.vflset/en_US/base.js"

    private fun player(nSolver: NSolver, signatureSolver: SignatureSolver = SignatureSolver { _, _ -> emptyMap() }) =
        OkHttpClient().let { http ->
            SignedInTvPlayer(
                youTubeAccount = YouTubeAccount(FakeYouTubeAuth(), InMemoryTokenStore(TOKENS), nowEpochSeconds = { 0 }),
                signatureTimestamps = HttpSignatureTimestampSource(
                    http,
                    iframeApiUrl = server.url("/iframe_api").toString(),
                    playerScriptUrl = { server.url("/tv.js").toString() },
                ),
                innerTubeClient = InnerTubeClient(
                    http,
                    playerUrl = server.url("/player").toString(),
                    nextUrl = server.url("/next").toString(),
                ),
                nSolver = nSolver,
                signatureSolver = signatureSolver,
            )
        }

    private fun enqueue(body: String) = server.enqueue(MockResponse.Builder().code(200).body(body).build())

    private fun theBuildIsAbcdef12() {
        enqueue("""var x = "player\/abcdef12\/";""")
        enqueue("""signatureTimestamp:20738""")
    }

    private fun solvesOnly(vararg scripts: String) = NSolver { challenges, playerUrl ->
        asked += playerUrl
        if (playerUrl in scripts) challenges.associateWith { "solved" } else emptyMap()
    }

    @Test
    fun `n is solved against the TV player of the build, which the signed-in client is`() = runBlocking {
        theBuildIsAbcdef12()
        enqueue(onePlainFormat())

        val result = player(solvesOnly(tvScript)).playerFor("vid", describe = false)

        assertNotNull("the TV script solved it, so the format is playable: $result", result)
        assertEquals(listOf(tvScript), asked)
    }

    @Test
    fun `the web script of the same build is asked only for what the TV script left unsolved`() = runBlocking {
        theBuildIsAbcdef12()
        enqueue(onePlainFormat())

        val result = player(solvesOnly(webScript)).playerFor("vid", describe = false)

        assertNotNull("the web script solved what the TV one could not: $result", result)
        assertEquals(listOf(tvScript, webScript), asked)
    }

    @Test
    fun `when neither script solves anything nothing is fetchable and the caller falls back`() = runBlocking {
        theBuildIsAbcdef12()
        enqueue(onePlainFormat())

        val result = player(solvesOnly()).playerFor("vid", describe = false)

        assertNull(result)
        assertEquals(listOf(tvScript, webScript), asked)
    }

    @Test
    fun `a ciphered format is signed against the TV player first too`() = runBlocking {
        theBuildIsAbcdef12()
        enqueue(onlyCiphered())
        val signedBy = mutableListOf<String>()
        val signatureSolver = SignatureSolver { challenges, playerUrl ->
            signedBy += playerUrl
            if (playerUrl == tvScript) challenges.associateWith { "SIGNED+$it" } else emptyMap()
        }

        val result = player(solvesOnly(tvScript), signatureSolver).playerFor("vid", describe = false)

        assertEquals(listOf(tvScript), signedBy)
        val url = (result as? PlayerResult.Success)?.streaming?.directlyPlayable?.singleOrNull()?.url?.value
        assertEquals("https://x.test/videoplayback?itag=251&n=solved&sig=SIGNED%2BABC", url)
    }

    private fun onePlainFormat() =
        """
        {"playabilityStatus":{"status":"OK"},
         "streamingData":{"formats":[
           {"itag":18,"mimeType":"video/mp4; codecs=\"avc1, mp4a\"","height":360,"bitrate":1000,
            "url":"https://x.test/videoplayback?itag=18&n=RAW&sig=keep"}]}}
        """.trimIndent()

    private fun onlyCiphered() =
        """
        {"playabilityStatus":{"status":"OK"},
         "streamingData":{"adaptiveFormats":[
           {"itag":251,"mimeType":"audio/webm; codecs=\"opus\"","bitrate":1000,
            "signatureCipher":"s=ABC&sp=sig&url=https%3A%2F%2Fx.test%2Fvideoplayback%3Fitag%3D251%26n%3DRAW"}]}}
        """.trimIndent()

    private companion object {
        val TOKENS = OAuthTokens(AccessToken("at"), RefreshToken("rt"), expiresAtEpochSeconds = 3_600)
    }
}
