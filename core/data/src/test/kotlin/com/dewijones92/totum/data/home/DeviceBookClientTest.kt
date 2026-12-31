package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Breadcrumbs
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

class DeviceBookClientTest {

    private val server = MockWebServer()
    private var now = 0L

    @Before
    fun start() {
        Breadcrumbs.clear()
        server.start()
    }

    @After
    fun stop() = server.close()

    private val book by lazy {
        DeviceBookClient(OkHttpClient(), { server.url("/fetch").toString().trimEnd('/') }) { "t-1" }
    }

    private fun answers(code: Int, body: String = """{"ok":true}""") {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
    }

    private fun logged() = Breadcrumbs.snapshot().joinToString("\n") { it.message }

    /** With an end to it: a request that never comes must be a red test and not one that hangs. */
    private fun next(): RecordedRequest = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS)) { "no request came" }

    @Test
    fun `what is known is asked with the ids of who is signed in`() = runTest {
        answers(200, """{"devices":[{"signIn":"a1","facts":{"model":"Acme","x":1},"toldAtMs":5,"later":{"x":1}}]}""")

        val answer = book.about(listOf("a1", "b2"))

        val known = KnownDevice("a1", facts = DeviceFacts(model = "Acme"), toldAtMs = 5)
        assertEquals(HomeAnswer.Ok(listOf(known)), answer)
        val request = next()
        assertEquals("POST /fetch/devices", "${request.method} ${request.target}")
        assertEquals("t-1", request.headers["X-Totum-Token"])
        assertEquals("""{"signedIn":["a1","b2"]}""", request.body?.utf8())
    }

    @Test
    fun `a home server from before the book says so, and that raises no banner of its own`() = runTest {
        answers(404, """{"error":"no such route: POST /devices"}""")
        val routesBefore = PiRouteMisses.process.routes.value

        assertTrue((book.about(listOf("a1")) as HomeAnswer.No).piTooOld)
        assertEquals(routesBefore, PiRouteMisses.process.routes.value)
    }

    @Test
    fun `an answer that cannot be read, or a refusal, is never quoted in the log`() = runTest {
        answers(200, """{"devices":[{"signIn":"a1","own":"Kitchen tablet","facts":7}]}""")
        answers(500, """{"error":"x","devices":"Kitchen tablet"}""")
        answers(200, """[{"id":"a1","name":"Kitchen tablet"},""")
        val signedIn = SignedInDevicesClient(OkHttpClient(), { "home.example" }, { "t-1" }) {
            server.url("/").toString().trimEnd('/')
        }

        assertEquals(HomePiCall.MADE_NO_SENSE, (book.about(listOf("a1")) as HomeAnswer.No).reason)
        assertEquals(500, (book.about(listOf("a1")) as HomeAnswer.No).httpCode)
        assertTrue(signedIn.list() is HomeAnswer.No)

        assertTrue(logged(), "not quoted" in logged())
        assertFalse(logged(), "Kitchen" in logged())
    }

    private fun teller(token: () -> String, sessions: SignedInDevicesApi) = DeviceTeller(
        sessions,
        book,
        token,
        own = { "own-a" },
        facts = { DeviceFacts(kind = DeviceFacts.PHONE, homeAddress = "192.0.2.7", timeZone = "Atlantis/Port") },
        nowMs = { now },
    )

    private class Listing(val id: String) : SignedInDevicesApi {
        var asked = 0
        override suspend fun list(): HomeAnswer<List<SignedInDevice>> {
            asked++
            return HomeAnswer.Ok(listOf(SignedInDevice("x9", "Other"), SignedInDevice(id, "Me", isThisOne = true)))
        }

        override suspend fun signOut(id: String): HomeAnswer<Unit> = HomeAnswer.Ok(Unit)

        override suspend fun letATvIn(id: String, name: String, visit: Boolean): HomeAnswer<TvToken> =
            HomeAnswer.No(HomePiCall.NEEDS_UPDATING)
    }

    @Test
    fun `a device tells of itself under its own sign-in, every quarter of an hour at most`() = runTest {
        repeat(4) { answers(200) }
        val sessions = Listing("a1")
        val teller = teller({ "t-1" }, sessions)

        teller.tell("first")
        teller.tell("too soon")
        assertEquals(1, server.requestCount)
        teller.tell("the page is open", now = true)
        now += DeviceTeller.EVERY_MS
        teller.tell("later")

        assertEquals(3, server.requestCount)
        assertEquals("it looks itself up once", 1, sessions.asked)
        val request = next()
        assertEquals("/fetch/devices/tell", request.target)
        val said = request.body?.utf8().orEmpty()
        assertTrue(said, "\"signIn\":\"a1\"" in said && "192.0.2.7" in said)
        listOf("192.0.2.7", "Atlantis").forEach { assertFalse(it, it in logged()) }
    }

    @Test
    fun `a new sign-in is looked up again, and without one nothing is told`() = runTest {
        repeat(2) { answers(200) }
        var token = ""
        val sessions = Listing("a1")
        val teller = teller({ token }, sessions)

        teller.tell("signed out")
        assertEquals(0, sessions.asked)
        token = "t-1"
        teller.tell("signed in")
        token = "t-2"
        teller.tell("signed in as another")

        assertEquals(2, sessions.asked)
        assertEquals(2, server.requestCount)
    }

    @Test
    fun `a word that did not arrive is told again next time, but an old home server is not asked at each look`() =
        runTest {
            answers(502)
            answers(404, """{"error":"no such route: POST /devices/tell"}""")
            val teller = teller({ "t-1" }, Listing("a1"))

            repeat(4) { teller.tell("with the inbox") }

            assertEquals(2, server.requestCount)
        }

    @Test
    fun `before it signs out a device asks to be forgotten`() = runTest {
        answers(200)

        teller({ "t-1" }, Listing("a1")).forget()

        val request = next()
        assertEquals("/fetch/devices/forget", request.target)
        assertEquals("""{"signIn":"a1"}""", request.body?.utf8())
    }
}
