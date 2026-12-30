package com.dewijones92.totum.data.home

import kotlinx.coroutines.test.runTest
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
import java.util.concurrent.TimeUnit

class SignedInDevicesClientTest {

    private val server = MockWebServer()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun client(token: String = "t-1") =
        SignedInDevicesClient(OkHttpClient(), { "home.example" }, { token }) {
            server.url("/").toString().trimEnd('/')
        }

    private fun answers(code: Int, body: String = "") {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
    }

    /** With an end to it: a request that never comes must be a red test and not one that hangs. */
    private fun next(): RecordedRequest = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS)) { "no request came" }

    @Test
    fun `the list is asked with this device's own token and read whole`() = runTest {
        answers(
            200,
            """[{"id":"a1","name":"Acme Phone","created":1700000000,"lastUsed":1700003600,"expires":1702595600,
                "current":true},
                {"id":"b2","name":"Kitchen tablet (77c1)","created":1700000001,"lastUsed":1700000002,"expires":1,
                "current":false}]""",
        )

        val answer = client().list()

        assertEquals(
            HomeAnswer.Ok(
                listOf(
                    SignedInDevice("a1", "Acme Phone", 1_700_000_000_000, 1_700_003_600_000, isThisOne = true),
                    SignedInDevice("b2", "Kitchen tablet (77c1)", 1_700_000_001_000, 1_700_000_002_000),
                ),
            ),
            answer,
        )
        val request = next()
        assertEquals("GET /auth/devices", "${request.method} ${request.target}")
        assertEquals("t-1", request.headers["X-Totum-Token"])
    }

    @Test
    fun `an entry of a kind this app does not know is still on the list`() = runTest {
        answers(
            200,
            """[{"id":"tv1","name":"Living room","tv":true,"letInBy":"a1","stay":"visit","until":1700009999,
                "ended":null,"more":{"deep":[1]}},
                {"id":"c3","created":"soon","lastUsed":1700000000.5},
                {"name":"no id"}, 7]""",
        )

        val devices = (client().list() as HomeAnswer.Ok).value

        assertEquals(
            listOf(
                SignedInDevice("tv1", "Living room", isTv = true),
                SignedInDevice("c3", "", signedInAtMs = null, lastUsedMs = 1_700_000_000_500),
            ),
            devices,
        )
    }

    @Test
    fun `ending a sign-in names the device and counts when the server had forgotten it already`() = runTest {
        answers(204)
        answers(404)

        assertEquals(HomeAnswer.Ok(Unit), client().signOut("b2&id=a1"))
        assertEquals(HomeAnswer.Ok(Unit), client().signOut("b2"))

        val request = next()
        assertEquals("POST", request.method)
        assertEquals("/auth/revoke", request.url.encodedPath)
        assertEquals(listOf("b2&id=a1"), request.url.queryParameterValues("id"))
        assertEquals("t-1", request.headers["X-Totum-Token"])
    }

    @Test
    fun `a refusal is not a sign-out`() = runTest {
        answers(401)
        answers(500)

        assertEquals(listOf(401, 500), List(2) { (client().signOut("b2") as HomeAnswer.No).httpCode })
    }

    @Test
    fun `an old server, a page in place of the list and no answer are three different things`() = runTest {
        answers(404)
        answers(200, "<html>Sign in</html>")
        val nobody = SignedInDevicesClient(OkHttpClient(), { "home.example" }, { "t-1" }) { "http://127.0.0.1:1" }

        assertEquals(404, (client().list() as HomeAnswer.No).httpCode)
        assertEquals(HomePiCall.MADE_NO_SENSE, (client().list() as HomeAnswer.No).reason)
        assertTrue((nobody.list() as HomeAnswer.No).unreachable)
    }

    @Test
    fun `a TV is let in by its id, its name and whose it is, and only its token is taken from the answer`() = runTest {
        answers(200, """{"token":"made-up-token-of-a-tv","id":"tv-1","stay":"visit","until":1700009999,"more":[1]}""")
        answers(200, """{"token":"made-up-token-of-a-tv"}""")

        val visit = client().letATvIn("tv-1", "A test TV & more", visit = true)
        client().letATvIn("tv-1", "A test TV", visit = false)

        assertEquals("made-up-token-of-a-tv", (visit as HomeAnswer.Ok).value.token)
        assertFalse("the token is in no text that is logged", "made-up" in visit.toString())
        val request = next()
        assertEquals("POST /auth/tv", "${request.method} ${request.target}")
        assertEquals("t-1", request.headers["X-Totum-Token"])
        assertEquals("id=tv-1&name=A%20test%20TV%20%26%20more&stay=visit", request.body?.utf8())
        assertEquals("id=tv-1&name=A%20test%20TV&stay=mine", next().body?.utf8())
    }

    @Test
    fun `a home server that cannot let a TV in yet says that it needs updating`() = runTest {
        answers(404)
        answers(200, "<html>Sign in</html>")
        answers(200, "{}")

        val tooOld = client().letATvIn("tv-1", "A test TV", visit = true) as HomeAnswer.No
        val pages = List(2) { client().letATvIn("tv-1", "A test TV", visit = true) as HomeAnswer.No }

        assertTrue(tooOld.piTooOld)
        assertEquals(HomePiCall.NEEDS_UPDATING, tooOld.reason)
        assertEquals(List(2) { HomePiCall.MADE_NO_SENSE }, pages.map { it.reason })
    }

    @Test
    fun `without a token nothing is asked`() = runTest {
        assertEquals(HomePiCall.NOT_SIGNED_IN, (client(token = "").list() as HomeAnswer.No).reason)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a device written to a log leaves its name out`() {
        assertFalse("Somebody" in SignedInDevice("a1", "Somebody's tablet").toString())
    }
}
