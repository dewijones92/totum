package com.dewijones92.totum.data.words

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.net.FetchResult
import com.dewijones92.totum.data.net.HttpTextFetcher
import com.dewijones92.totum.data.net.OkHttpTextFetcher
import com.dewijones92.totum.data.transcript.Cue
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import okhttp3.Headers
import okhttp3.Headers.Companion.headersOf
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LrcLibIsAskedPolitelyTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val asked = mutableListOf<String>()
    private var answer: FetchResult = FetchResult.Success("[]")
    private var time = 1_800_000_000_000L
    private val web = HttpTextFetcher { url ->
        asked += url.value
        answer
    }

    private fun service() = LrcLib(KeptAnswers(web, folder.root) { time })

    private val song = SongAsked("Nobody - Don't Fold the Map (Official Video)", "Nobody & Friend", lengthMs = 61_000)

    @Test
    fun `it is told the title and the first artist, and nothing else`() = runTest {
        service().search(song)

        assertEquals(
            listOf("https://lrclib.net/api/search?track_name=Don%27t+Fold+the+Map&artist_name=Nobody"),
            asked,
        )
    }

    @Test
    fun `an answer is read with its lines, and what it lacks is left out`() = runTest {
        answer = FetchResult.Success(
            """[{"id":7,"trackName":"Don't Fold the Map","artistName":"Nobody","albumName":"","duration":61.4,"new":1,
                "plainLyrics":"la","syncedLyrics":"[00:01.00]la"},
                {"id":8,"trackName":"Don't Fold the Map","artistName":"Nobody",
                "plainLyrics":null,"syncedLyrics":null}]""",
        )

        assertEquals(
            WordsAnswer.Found(
                listOf(
                    SongWords(7, "Don't Fold the Map", "Nobody", null, 61_400, listOf(Cue(1_000, 61_400, "la")), "la"),
                    SongWords(8, "Don't Fold the Map", "Nobody", null, null, emptyList(), null),
                ),
            ),
            service().search(song),
        )
    }

    @Test
    fun `an answer that is no list is a failure`() = runTest {
        answer = FetchResult.Success("<html>")

        assertTrue(service().search(song) is WordsAnswer.Failed)

        answer = FetchResult.Success("[]")
        assertEquals("it is not kept either", WordsAnswer.Found(emptyList()), service().search(song))
    }

    @Test
    fun `the same song is asked about once, and nothing found is asked again after a week`() = runTest {
        repeat(2) { service().search(song) }
        assertEquals(1, asked.size)

        time += WEEK_MS + 1
        answer = FetchResult.Success("""[{"id":7,"trackName":"a","artistName":"b"}]""")
        service().search(song)
        assertEquals(2, asked.size)

        time += WEEK_MS + 1
        service().search(song)
        assertEquals("something found is kept longer", 2, asked.size)
    }

    @Test
    fun `when it wants quiet it is left alone for as long as it said, and then asked again`() = runTest {
        val service = service()
        answer = FetchResult.Failure("HTTP 429", httpStatus = 429, retryAfterS = 90)
        assertEquals(WordsAnswer.Failed("HTTP 429", 90), service.search(song))

        time += 30_000
        assertEquals(60L, (service.search(song.copy(title = "Another")) as WordsAnswer.Failed).retryAfterS)
        assertEquals(1, asked.size)

        time += 60_000
        answer = FetchResult.Success("[]")
        assertEquals(WordsAnswer.Found(emptyList()), service.search(song))
    }

    @Test
    fun `a failure is not kept`() = runTest {
        answer = FetchResult.Failure("no network")
        service().search(song)
        answer = FetchResult.Success("[]")

        assertEquals(WordsAnswer.Found(emptyList()), service().search(song))
    }

    @Test
    fun `one question at a time`() = runTest {
        var together = 0
        var most = 0
        val slow = HttpTextFetcher {
            most = maxOf(most, ++together)
            delay(50)
            together--
            FetchResult.Success("[]")
        }
        val service = LrcLib(KeptAnswers(slow, folder.root))

        (1..4).map { async { service.search(song.copy(title = "Song $it")) } }.awaitAll()

        assertEquals(1, most)
    }

    @Test
    fun `it hears that Totum asks, and through the same client nobody else does`() = runTest {
        val heard = mutableListOf<Pair<String, Headers>>()
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            heard += request.url.host to request.headers
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("[]".toResponseBody()).build()
        }.build()

        LrcLib.askedBy(totumVersion = "1.2.3", client, folder.root).search(song)
        OkHttpTextFetcher(client).fetch(HttpUrl.of("https://feeds.example/a.xml"))

        assertEquals(
            listOf(
                "lrclib.net" to headersOf("User-Agent", "Totum v1.2.3 (https://github.com/dewijones92/totum)"),
                "feeds.example" to headersOf(),
            ),
            heard,
        )
    }

    private companion object {
        const val WEEK_MS = 7 * 86_400_000L
    }
}
