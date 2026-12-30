package com.dewijones92.totum.data.ask

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import kotlinx.coroutines.test.runTest
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class HttpAskServiceTest {

    private val server = MockWebServer()
    private val request = AskRequest(listOf(AskTurn("a Grumbark film")))

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun service(token: String = "device-token") =
        HttpAskService(OkHttpClient(), server.url("/fetch").toString().trimEnd('/'), { token }, pollMs = 1)

    private fun job(state: String, extra: String = "") =
        MockResponse.Builder().code(200).body("""{"id":"j1","state":"$state","elapsedMs":900$extra}""").build()

    private val answer = ""","ask":{"suggestions":[""" +
        """{"kind":"film","title":"Zib","year":2018,"why":"dragons","searchWords":"Zib 2018"}]}"""

    @Test
    fun `an ask is started, polled and answered, carrying the device token`() = runTest {
        server.enqueue(job("running"))
        server.enqueue(job("running"))
        server.enqueue(job("done", answer))
        val progress = mutableListOf<Long>()
        val outcome = service().ask(request) { progress += it }
        assertEquals("Zib", (outcome as AskOutcome.Answered).value.suggestions.single().title)
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/fetch/ask", post.url.encodedPath)
        assertEquals("device-token", post.headers[HomeServerAuth.HEADER])
        assertEquals("/fetch/job/j1", server.takeRequest().url.encodedPath)
        assertEquals(listOf(900L, 900L), progress)
    }

    @Test
    fun `a poll lost to a bad signal is just tried again`() = runTest {
        server.enqueue(job("running"))
        server.enqueue(MockResponse.Builder().code(502).body("bad gateway").build())
        server.enqueue(job("done", answer))
        assertTrue(service().ask(request) is AskOutcome.Answered)
    }

    @Test
    fun `a failed job says why`() = runTest {
        server.enqueue(job("running"))
        server.enqueue(job("failed", ""","error":"claude said no""""))
        assertEquals(AskOutcome.Failed("❌ claude said no", WhoseWords.Others("job FAILED")), service().ask(request))
    }

    @Test
    fun `why an ask failed is on the screen and not in the log, because it can quote what was asked`() = runTest {
        val before = Diag.sink
        val logged = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
        val outcome = try {
            server.enqueue(job("failed", ""","error":"no structured answer: a Grumbark film""""))
            service().ask(request)
        } finally {
            Diag.sink = before
        }
        assertEquals("❌ no structured answer: a Grumbark film", (outcome as AskOutcome.Failed).reason)
        assertTrue(logged.toString(), logged.any { "ask job j1: job FAILED, 39 characters" in it })
        assertFalse("$logged $outcome", "Grumbark" in "$logged $outcome")
    }

    private fun refusal(code: Int, body: String) = MockResponse.Builder().code(code).body(body).build()

    private suspend fun forTheLogOf(service: HttpAskService = service()) =
        (service.ask(request) as AskOutcome.Failed).forTheLog

    @Test
    fun `a busy home server, a lost one and a missing token can still be told apart in the log`() = runTest {
        server.enqueue(refusal(503, "busy"))
        assertEquals("❌ The home server said no (HTTP 503)", forTheLogOf())
        server.enqueue(refusal(404, """{"error":"no such route: POST /ask"}"""))
        assertEquals("⚠️ The home server needs updating for this", forTheLogOf())
        assertEquals("❌ Not signed in to the home server", forTheLogOf(service(token = "")))
        server.enqueue(job("failed"))
        assertEquals("❌ No answer", forTheLogOf())
    }

    @Test
    fun `what a home server wrote itself is a length after its code, also in the lines of the call`() = runTest {
        val before = Diag.sink
        val logged = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
        try {
            server.enqueue(refusal(422, """{"error":"cannot do a Grumbark film"}"""))
            assertEquals("HTTP 422, 27 characters", forTheLogOf())
            server.enqueue(refusal(200, "a Grumbark film and no JSON"))
            assertEquals("❌ The home server's answer made no sense", forTheLogOf())
        } finally {
            Diag.sink = before
        }
        assertTrue(logged.toString(), logged.any { "HTTP 422" in it })
        assertTrue(logged.toString(), logged.none { "Grumbark" in it })
    }

    @Test
    fun `a reason that nobody vouched for counts as a quote`() {
        assertEquals("15 characters", AskOutcome.Failed("a Grumbark film").forTheLog)
        assertEquals("Failed(15 characters)", AskOutcome.Failed("a Grumbark film").toString())
    }

    @Test
    fun `no token means no request at all`() = runTest {
        assertTrue(service(token = "").ask(request) is AskOutcome.Failed)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a job that never finishes is given up on`() = runTest {
        server.enqueue(job("running"))
        repeat(20) { server.enqueue(job("running")) }
        var ticks = 0L
        val slow =
            HttpAskService(
                OkHttpClient(),
                server.url("/fetch").toString().trimEnd('/'),
                { "t" },
                pollMs = 1,
                giveUpMs = 5,
                clock = { ticks++ },
            )
        assertEquals(AskOutcome.Failed("❌ The home server took too long", WhoseWords.Totums), slow.ask(request))
    }

    @Test
    fun `a job the Pi no longer knows ends at once with a plain message`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.method == "POST") job("running") else MockResponse.Builder().code(404).body("{}").build()
        }
        val lost = HttpAskService(
            OkHttpClient(),
            server.url("/fetch").toString().trimEnd('/'),
            { "t" },
            pollMs = 1,
            giveUpMs = 1_500,
        )

        assertEquals(AskOutcome.Failed(JOB_LOST_MESSAGE, WhoseWords.Totums), lost.ask(request))
        assertTrue("polled ${server.requestCount} times", server.requestCount <= 3)
    }
}
