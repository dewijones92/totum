package com.dewijones92.totum.data.ai

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.data.ask.AskOutcome
import com.dewijones92.totum.data.ask.JOB_LOST_MESSAGE
import com.dewijones92.totum.data.ask.WhoseWords
import com.dewijones92.totum.data.spoiler.SpoilerAnswer
import com.dewijones92.totum.data.spoiler.SpoilerQuery
import com.dewijones92.totum.data.spoiler.SpoilerRequest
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

class HttpAiJobsTest {

    private val server = MockWebServer()
    private val request = SpoilerRequest(listOf(SpoilerQuery("a", "Alcobar beats Sollner", "Tennis Tub")))

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun jobs(token: String = "device-token") =
        HttpAiJobs(OkHttpClient(), server.url("/fetch").toString().trimEnd('/'), { token }, pollMs = 1)

    private fun status(state: String, extra: String = "") =
        MockResponse.Builder().code(200).body("""{"id":"j1","state":"$state","elapsedMs":700$extra}""").build()

    private suspend fun run(client: HttpAiJobs = jobs()): AskOutcome<SpoilerAnswer> = client.run(
        AiTasks.SPOILER,
        request,
        SpoilerRequest.serializer(),
        SpoilerAnswer.serializer(),
    )

    @Test
    fun `a task is posted, polled and answered, carrying the device token`() = runTest {
        server.enqueue(status("running"))
        server.enqueue(status("running"))
        val answer = ""","result":{"verdicts":[{"id":"a","spoils":true,"safeTitle":"Alcobar v Sollner"}]}"""
        server.enqueue(status("done", answer))
        val outcome = run()
        assertEquals("Alcobar v Sollner", (outcome as AskOutcome.Answered).value.verdicts.single().safeTitle)
        val post = server.takeRequest()
        assertEquals("POST", post.method)
        assertEquals("/fetch/ai/spoiler", post.url.encodedPath)
        assertEquals("device-token", post.headers[HomeServerAuth.HEADER])
        assertTrue(post.body!!.utf8().contains("Alcobar beats Sollner"))
        assertEquals("/fetch/ai/job/j1", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `a failed job says why`() = runTest {
        server.enqueue(status("running"))
        server.enqueue(status("failed", ""","error":"claude said no""""))
        assertEquals(AskOutcome.Failed("❌ claude said no", WhoseWords.Others("job FAILED")), run())
    }

    @Test
    fun `why a job failed is not in the log, because it can quote what was asked`() = runTest {
        val before = Diag.sink
        val logged = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, _ -> logged += message }
        try {
            server.enqueue(status("failed", ""","error":"no structured answer: Alcobar beats Sollner""""))
            run()
        } finally {
            Diag.sink = before
        }
        assertTrue(logged.toString(), logged.any { "spoiler job j1: job FAILED, 45 characters" in it })
        assertFalse(logged.toString(), logged.any { "Alcobar" in it })
    }

    @Test
    fun `an answer that does not fit is not quoted in the log`() = runTest {
        val before = Diag.sink
        val logged = CopyOnWriteArrayList<String>()
        Diag.sink = Diag.Sink { _, _, message, thrown -> logged += "$message $thrown" }
        try {
            server.enqueue(status("done", ""","result":{"verdicts":"Alcobar beats Sollner"}"""))
            assertEquals("❌ No answer", (run() as AskOutcome.Failed).forTheLog)
        } finally {
            Diag.sink = before
        }
        assertTrue(logged.toString(), logged.any { "the answer did not fit (" in it })
        assertFalse(logged.toString(), logged.any { "Alcobar" in it })
    }

    @Test
    fun `an answer that does not fit the shape is a failure, not a crash`() = runTest {
        server.enqueue(status("done", ""","result":{"nonsense":1}"""))
        assertTrue(run() is AskOutcome.Failed)
    }

    @Test
    fun `no token means no request at all`() = runTest {
        assertTrue(run(jobs(token = "")) is AskOutcome.Failed)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a poll lost to a bad signal is just tried again`() = runTest {
        server.enqueue(status("running"))
        server.enqueue(MockResponse.Builder().code(502).body("bad gateway").build())
        server.enqueue(status("done", ""","result":{"verdicts":[]}"""))
        assertTrue(run() is AskOutcome.Answered)
    }

    @Test
    fun `a job the Pi no longer knows ends at once with a plain message`() = runTest {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                if (request.method == "POST") status("running") else MockResponse.Builder().code(404).body("{}").build()
        }
        val outcome = HttpAiJobs(
            OkHttpClient(),
            server.url("/fetch").toString().trimEnd('/'),
            { "device-token" },
            pollMs = 1,
            giveUpMs = 1_500,
        ).run(AiTasks.SPOILER, request, SpoilerRequest.serializer(), SpoilerAnswer.serializer())

        assertEquals(AskOutcome.Failed(JOB_LOST_MESSAGE, WhoseWords.Totums), outcome)
        assertTrue("polled ${server.requestCount} times", server.requestCount <= 3)
    }
}
