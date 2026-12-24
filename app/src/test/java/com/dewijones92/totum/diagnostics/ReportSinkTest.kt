package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.HomeServerAuth
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Duration
import java.util.zip.GZIPInputStream

class ReportSinkTest {
    private val server = MockWebServer()

    @Before fun start() = server.start()

    @After fun stop() {
        server.close()
        HomeServerAuth.use({ null }, { "" })
    }

    private fun sink(
        now: () -> Long = System::currentTimeMillis,
        endpoint: () -> String? = { server.url("/ingest").toString() },
    ) = ReportSink(OkHttpClient(), endpoint, SendBudget.DEFAULT, now)

    private fun signedIn() = HomeServerAuth.use({ "totum.home.test" }, { "device-token" }, { server.hostName })

    private fun acceptGz(id: String = ID) = server.enqueue(
        MockResponse.Builder().code(202).body("""{"id":"$id"}""").build(),
    )

    private fun answer(code: Int, body: String = "") = server.enqueue(
        MockResponse.Builder().code(code).body(body).build()
    )

    private fun RecordedRequest.unzipped(): String =
        GZIPInputStream(requireNotNull(body).toByteArray().inputStream()).bufferedReader().use { it.readText() }

    @Test
    fun `a report carries the token to the sink of the configured home server`() = runBlocking<Unit> {
        signedIn()
        acceptGz()

        val sent = sink().post("{}", "diagnostics")

        assertTrue(sent)
        assertEquals("device-token", server.takeRequest().headers[HomeServerAuth.HEADER])
    }

    @Test
    fun `an endpoint that is not the configured sink gets nothing, not even the token`() = runBlocking<Unit> {
        HomeServerAuth.use({ "totum.home.test" }, { "device-token" }, { "crashlog.home.test" })

        val sent = sink().post("{}", "diagnostics")

        assertFalse(sent)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `signed out sends nothing`() = runBlocking<Unit> {
        HomeServerAuth.use({ "totum.home.test" }, { "" }, { server.hostName })

        val sent = sink().post("{}", "diagnostics")

        assertFalse(sent)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a report goes gzipped to the gz path by POST, and a refusal is a failure`() = runBlocking<Unit> {
        signedIn()
        answer(500)

        val sent = sink().post("""{"a":1}""", "diagnostics")

        assertFalse(sent)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/ingest/gz", request.url.encodedPath)
        assertEquals("""{"a":1}""", request.unzipped())
        assertTrue(request.headers["Content-Type"].orEmpty().startsWith("application/gzip"))
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `a sink that cannot be reached is a failure and does not throw`() = runBlocking<Unit> {
        signedIn()
        val address = server.url("/ingest").toString()
        server.close()

        assertFalse(sink(endpoint = { address }).post("{}", "diagnostics"))
    }

    @Test
    fun `no home server means no endpoint and nothing is sent`() = runBlocking<Unit> {
        HomeServerAuth.use({ null }, { "device-token" })

        assertNull(HomeServerAuth.reportEndpoint())
        assertFalse(ReportSink(OkHttpClient()).post("{}", "diagnostics"))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a report that is accepted hands back the sink's reply, id included`() = runBlocking<Unit> {
        signedIn()
        acceptGz("20261114T120000-abcd1234")

        val reply = sink().postReport("{}", "diagnostics")

        assertTrue(reply.accepted)
        assertEquals(202, reply.code)
        assertEquals("20261114T120000-abcd1234", reply.reportId())
    }

    @Test
    fun `a report names itself with its key, so a repeat of it can be recognised`() = runBlocking<Unit> {
        signedIn()
        acceptGz()

        sink().postReport("{}", "diagnostics", key = "1764750801334-abc.json")

        assertEquals("1764750801334-abc.json", server.takeRequest().headers[ReportSink.REPORT_KEY_HEADER])
    }

    @Test
    fun `a sink that has no gz path gets the plain JSON instead, and the refusal is remembered`() = runBlocking<Unit> {
        signedIn()
        answer(404)
        answer(202)
        answer(202)
        val sink = sink()

        val first = sink.postReport("""{"a":1}""", "diagnostics", key = "k1")
        val second = sink.postReport("""{"b":2}""", "diagnostics", key = "k2")

        assertTrue(first.accepted)
        assertTrue(second.accepted)
        val (gz, plain, laterPlain) = List(3) { server.takeRequest() }
        assertEquals("/ingest/gz", gz.url.encodedPath)
        assertEquals("/ingest", plain.url.encodedPath)
        assertEquals("""{"a":1}""", plain.body?.utf8())
        assertTrue(plain.headers["Content-Type"].orEmpty().startsWith("application/json"))
        assertEquals("k1", plain.headers[ReportSink.REPORT_KEY_HEADER])
        assertEquals("/ingest", laterPlain.url.encodedPath)
        assertEquals(3, server.requestCount)
    }

    @Test
    fun `a gz path that is answered with something other than a report id is not trusted`() = runBlocking<Unit> {
        signedIn()
        answer(200, "<html>sign in</html>")
        answer(202)

        val reply = sink().postReport("{}", "diagnostics")

        assertTrue(reply.accepted)
        assertEquals("/ingest/gz", server.takeRequest().url.encodedPath)
        assertEquals("/ingest", server.takeRequest().url.encodedPath)
    }

    @Test
    fun `a PC screen address that is kept shows the gz path works`() = runBlocking<Unit> {
        signedIn()
        answer(202, """{"screen":"kept"}""")
        acceptGz()
        val sink = sink()

        assertTrue(sink.post("""{"kind":"screen"}""", "PC screen address"))
        assertEquals(ID, sink.postReport("{}", "diagnostics").reportId())

        assertEquals(listOf("/ingest/gz", "/ingest/gz"), List(2) { server.takeRequest().url.encodedPath })
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a PC screen address that is refused is not sent again as plain JSON`() = runBlocking<Unit> {
        signedIn()
        answer(400, """{"screen":"refused"}""")
        acceptGz()
        val sink = sink()

        assertFalse(sink.post("""{"kind":"screen"}""", "PC screen address"))
        assertEquals(ID, sink.postReport("{}", "diagnostics").reportId())

        assertEquals(listOf("/ingest/gz", "/ingest/gz"), List(2) { server.takeRequest().url.encodedPath })
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `an old sink that takes a report without giving an id is still found out after a kept address`() =
        runBlocking<Unit> {
            signedIn()
            answer(202, """{"screen":"kept"}""")
            answer(202)
            answer(202)
            answer(202)
            val sink = sink()

            sink.post("""{"kind":"screen"}""", "PC screen address")
            assertTrue(sink.postReport("{}", "diagnostics").accepted)
            assertTrue(sink.postReport("{}", "diagnostics").accepted)

            assertEquals(
                listOf("/ingest/gz", "/ingest/gz", "/ingest", "/ingest"),
                List(4) { server.takeRequest().url.encodedPath },
            )
            assertEquals(4, server.requestCount)
        }

    @Test
    fun `a redirect from the gz path is not followed, and the plain JSON goes instead`() = runBlocking<Unit> {
        signedIn()
        server.enqueue(
            MockResponse.Builder().code(302).addHeader("Location", server.url("/login").toString()).build(),
        )
        answer(202)

        val reply = sink().postReport("{}", "diagnostics")

        assertTrue(reply.accepted)
        assertEquals("/ingest/gz", server.takeRequest().url.encodedPath)
        assertEquals("/ingest", server.takeRequest().url.encodedPath)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a gz path that is down or full is not mistaken for one that does not exist`() = runBlocking<Unit> {
        signedIn()
        answer(503)
        answer(413)

        assertEquals(503, sink().postReport("{}", "diagnostics").code)
        assertEquals(413, sink().postReport("{}", "diagnostics").code)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a sink that lacked the gz path is asked again an hour later`() = runBlocking<Unit> {
        signedIn()
        var clock = 1_000_000L
        answer(404)
        answer(202)
        answer(202, """{"id":"$ID"}""")
        val sink = sink(now = { clock })

        sink.postReport("{}", "diagnostics")
        clock += Duration.ofMinutes(61).toMillis()
        val later = sink.postReport("{}", "diagnostics")

        assertEquals(ID, later.reportId())
        assertEquals(listOf("/ingest/gz", "/ingest", "/ingest/gz"), List(3) { server.takeRequest().url.encodedPath })
    }

    @Test
    fun `a reply with no report id reads as none`() {
        assertNull(SinkReply(202, "").reportId())
        assertNull(SinkReply(202, null).reportId())
        assertNull(SinkReply(202, """{"id":"../../etc"}""").reportId())
        assertNull(SinkReply(202, "not json").reportId())
    }

    @Test
    fun `a refusal says whether a retry could help`() {
        assertTrue(SinkReply(null, null).retryable)
        assertTrue(SinkReply(503, null).retryable)
        assertTrue(SinkReply(429, null).retryable)
        assertTrue(SinkReply(408, null).retryable)
        assertFalse(SinkReply(413, null).retryable)
        assertFalse(SinkReply(400, null).retryable)
        assertFalse(SinkReply(404, null).retryable)
        assertFalse(SinkReply(202, null).retryable)
    }

    @Test
    fun `a state names its report in a header when it has one, and only then`() = runBlocking<Unit> {
        signedIn()
        answer(202)
        answer(202)
        val state = sink()

        state.postState(byteArrayOf(0x1f, 0x8b.toByte()), "state", "20261114T120000-abcd1234")
        state.postState(byteArrayOf(0x1f, 0x8b.toByte()), "state", null)

        assertEquals("20261114T120000-abcd1234", server.takeRequest().headers[ReportSink.REPORT_ID_HEADER])
        assertNull(server.takeRequest().headers[ReportSink.REPORT_ID_HEADER])
    }

    @Test
    fun `a state carries its key too`() = runBlocking<Unit> {
        signedIn()
        answer(202)

        sink().postState(byteArrayOf(1), "state", null, key = "1764-abc.json.state")

        assertEquals("1764-abc.json.state", server.takeRequest().headers[ReportSink.REPORT_KEY_HEADER])
    }

    @Test
    fun `a state that is refused hands back its code`() = runBlocking<Unit> {
        signedIn()
        answer(413)

        val reply = sink().postState(byteArrayOf(1), "state", null)

        assertFalse(reply.accepted)
        assertEquals(413, reply.code)
    }

    @Test
    fun `a state that cannot be posted has no code at all`() = runBlocking<Unit> {
        HomeServerAuth.use({ null }, { "device-token" })

        assertNull(ReportSink(OkHttpClient()).postState(byteArrayOf(1), "state", null).code)
    }

    @Test
    fun `the time allowed grows with the body, from a floor to a ceiling`() {
        val small = SendBudget.DEFAULT.forBytes(2_000)
        val report = SendBudget.DEFAULT.forBytes(250_000)
        val state = SendBudget.DEFAULT.forBytes(1_500_000)
        val huge = SendBudget.DEFAULT.forBytes(40_000_000)

        assertEquals(Duration.ofSeconds(45), small)
        assertTrue(report > small)
        assertTrue(state > report)
        assertEquals(Duration.ofSeconds(360), huge)
    }

    private companion object {
        const val ID = "20261114T120000-abcd1234"
    }
}
