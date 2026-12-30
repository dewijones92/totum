package com.dewijones92.totum.data.home

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class HomePiCallTest {

    private val server = MockWebServer()
    private val misses = PiRouteMisses()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun pi(token: String = "device") = HomePiCall(OkHttpClient(), { token }, "test", misses)

    private fun get(path: String) = { Request.Builder().url(server.url(path)).get() }

    /** Runs [then] with a call that has reached the server, which gives no answer before `answer` is counted down. */
    private fun whileUnanswered(
        request: () -> Request.Builder,
        by: HomePiCall = pi(),
        then: suspend CoroutineScope.(call: Job, answer: CountDownLatch) -> Unit,
    ) {
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                asked.countDown()
                answer.await(30, TimeUnit.SECONDS)
                return MockResponse.Builder().code(200).body("{}").build()
            }
        }
        try {
            runBlocking {
                val call = launch { by.call("x", request) { it } }
                assertTrue(withContext(Dispatchers.IO) { asked.await(10, TimeUnit.SECONDS) })
                then(call, answer)
            }
        } finally {
            answer.countDown()
        }
    }

    @Test
    fun `a question that is cancelled ends at once, also when the server never answers`() =
        whileUnanswered(get("/x")) { call, _ ->
            assertNotNull("still waiting", withTimeoutOrNull(5.seconds) { call.cancelAndJoin() })
        }

    @Test
    fun `a question that has to be a POST ends at once too`() = whileUnanswered(
        { get("/x")().post("{}".toRequestBody()) },
        HomePiCall(OkHttpClient(), { "device" }, "test", misses, onlyAsks = true),
    ) { call, _ ->
        assertNotNull("still waiting", withTimeoutOrNull(5.seconds) { call.cancelAndJoin() })
    }

    @Test
    fun `a command that is cancelled is still seen through`() =
        whileUnanswered({ get("/x")().post("{}".toRequestBody()) }) { call, answer ->
            assertNull("cut off", withTimeoutOrNull(500.milliseconds) { call.cancelAndJoin() })

            answer.countDown()
            assertNotNull("still waiting", withTimeoutOrNull(5.seconds) { call.join() })
        }

    @Test
    fun `a plain reason gets a cross in front`() {
        assertEquals("❌ unreadable request", HomePiCall.emojiLed("unreadable request"))
        assertEquals("❌ 404 from Jellyfin", HomePiCall.emojiLed("404 from Jellyfin"))
        assertEquals("❌ Épisode introuvable", HomePiCall.emojiLed("Épisode introuvable"))
    }

    @Test
    fun `a reason that already starts with an emoji is left alone, even one Unicode files as a letter`() {
        assertEquals("❌ Not enough space", HomePiCall.emojiLed("❌ Not enough space"))
        assertEquals("⚠️ Slow", HomePiCall.emojiLed("⚠️ Slow"))
        assertEquals("ℹ️ Jellyfin isn't set up", HomePiCall.emojiLed("ℹ️ Jellyfin isn't set up"))
        assertEquals("🚫 Refused", HomePiCall.emojiLed("🚫 Refused"))
    }

    @Test
    fun `surrounding space is trimmed either way`() {
        assertEquals("❌ spaced", HomePiCall.emojiLed("  spaced \n"))
        assertEquals("⚠️ spaced", HomePiCall.emojiLed("  ⚠️ spaced "))
    }

    @Test
    fun `an unknown route means the home server is out of date`() {
        assertEquals(HomePiCall.NEEDS_UPDATING, HomePiCall.reasonFor(404, "no such route: GET /jellyfin/browse"))
        assertEquals(HomePiCall.NEEDS_UPDATING, HomePiCall.reasonFor(404, "No such route"))
        assertEquals("⚠️ The home server needs updating for this", HomePiCall.NEEDS_UPDATING)
    }

    @Test
    fun `other reasons keep their own words`() {
        assertEquals("❌ Jellyfin said no", HomePiCall.reasonFor(502, "Jellyfin said no"))
        assertEquals("❌ The home server said no (HTTP 500)", HomePiCall.reasonFor(500, null))
    }

    @Test
    fun `the request is built off the thread that called, so a main thread never parses the address`() {
        val callers = Executors.newSingleThreadExecutor { Thread(it, "pretend-main") }
        val dispatcher = callers.asCoroutineDispatcher()
        server.enqueue(MockResponse.Builder().code(200).body("""{"ok":true}""").build())
        var builtOn = ""
        var calledFrom = ""

        try {
            runBlocking(dispatcher) {
                calledFrom = Thread.currentThread().name
                pi().call("GET /x", {
                    builtOn = Thread.currentThread().name
                    Request.Builder().url(server.url("/x")).get()
                }) { it }
            }
        } finally {
            callers.shutdown()
        }

        assertTrue(calledFrom, calledFrom.startsWith("pretend-main"))
        assertFalse("the request was built on the caller's thread: $builtOn", builtOn.startsWith("pretend-main"))
        assertTrue(builtOn, builtOn.startsWith("DefaultDispatcher-worker"))
    }

    @Test
    fun `a route the Pi does not know is an answer of too old, and is remembered for the banner`() {
        server.enqueue(MockResponse.Builder().code(404).body("""{"error":"no such route: GET /inbox"}""").build())

        val answer = runBlocking { pi().call("GET /inbox", get("/inbox")) { it } }

        val no = answer as HomeAnswer.No
        assertTrue(no.piTooOld)
        assertEquals(HomePiCall.NEEDS_UPDATING, no.reason)
        assertEquals(404, no.httpCode)
        assertEquals(PiReach.TOO_OLD, PiReach.of(no))
        assertEquals(listOf("GET /inbox"), misses.routes.value)
    }

    @Test
    fun `a 404 that is not an unknown route is not too old, and the same route is held once`() {
        server.enqueue(MockResponse.Builder().code(404).body("""{"error":"job not found"}""").build())
        val gone = runBlocking { pi().call("GET /job/1", get("/job/1")) { it } } as HomeAnswer.No
        assertFalse(gone.piTooOld)
        assertEquals(PiReach.NO_ANSWER, PiReach.of(gone))
        assertTrue(misses.routes.value.isEmpty())

        repeat(2) {
            server.enqueue(MockResponse.Builder().code(404).body("""{"error":"no such route: GET /x"}""").build())
            runBlocking { pi().call("GET /x", get("/x")) { it } }
        }
        assertEquals(listOf("GET /x"), misses.routes.value)
    }

    @Test
    fun `not set up is only what the home server says in so many words, and an older one never does`() {
        fun askedOf(code: Int, body: String): HomeAnswer.No {
            server.enqueue(MockResponse.Builder().code(code).body(body).build())
            return runBlocking { pi().call("GET /x", get("/x")) { it } } as HomeAnswer.No
        }

        val said = askedOf(NotSetUpAnswer.CODE, NotSetUpAnswer.of("ℹ️ no \"user\" is set up"))
        assertTrue(said.notSetUp)
        assertEquals("ℹ️ no \"user\" is set up", said.reason)
        assertFalse("an older one", askedOf(503, """{"error":"ℹ️ no user is set up"}""").notSetUp)
        assertFalse(askedOf(503, "<html>Service Temporarily Unavailable</html>").notSetUp)
        assertFalse("nothing at all", askedOf(503, "").notSetUp)
        assertFalse(askedOf(502, """{"error":"❌ Jellyfin did not answer"}""").notSetUp)
        assertFalse(askedOf(503, """{"error":"❌ x","notSetUp":"yes"}""").notSetUp)
    }

    @Test
    fun `an answer is reached, and forgetting the missed routes empties the record`() {
        server.enqueue(MockResponse.Builder().code(200).body("""{"ok":true}""").build())
        val ok = runBlocking { pi().call("GET /x", get("/x")) { it } }
        assertEquals(PiReach.REACHED, PiReach.of(ok))

        misses.record("GET /inbox")
        misses.clear("the Pi was updated")
        assertTrue(misses.routes.value.isEmpty())
    }
}
