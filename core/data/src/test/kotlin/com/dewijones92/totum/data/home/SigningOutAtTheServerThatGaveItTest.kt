package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.data.testing.HomesOverTls
import com.dewijones92.totum.data.testing.HomesOverTls.Companion.HOME
import com.dewijones92.totum.data.testing.HomesOverTls.Companion.LONGER
import com.dewijones92.totum.data.testing.HomesOverTls.Companion.OTHER
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.UnknownHostException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/** ADR 341: the old token goes to the server that gave it and to nobody else, whatever the settings say by then. */
class SigningOutAtTheServerThatGaveItTest {

    private val homes = HomesOverTls()
    private val elsewhere = HomesOverTls()
    private val plain = MockWebServer()
    private val logged = mutableListOf<String>()
    private val sinkBefore = Diag.sink

    /** As the settings are once another home server has been signed in to. */
    private var newHost = HomeServerHosts.app(OTHER)
    private var newToken = "t-new"

    @Before
    fun start() {
        homes.start()
        elsewhere.start()
        plain.start()
        HomeServerAuth.use(host = { newHost }, token = { newToken })
        Diag.sink = Diag.Sink { _, _, message, error -> synchronized(logged) { logged += "$message $error" } }
    }

    @After
    fun stop() {
        Diag.sink = sinkBefore
        HomeServerAuth.use(host = { null }, token = { "" })
        homes.close()
        elsewhere.close()
        plain.close()
    }

    private val client = HomeSignInClient(homes.client, hostOf = homes::hostOf)

    private fun end(with: HomeSignInClient = client) = runBlocking { with.end(HOME, "t-old") }

    private fun answers(code: Int = 204, leadTo: String? = null) {
        val answer = MockResponse.Builder().code(code)
        homes.server.enqueue(answer.apply { leadTo?.let { addHeader("Location", it) } }.build())
    }

    private fun MockWebServer.next(): RecordedRequest =
        requireNotNull(takeRequest(5, TimeUnit.SECONDS)) { "no request came" }

    private val RecordedRequest.token get() = headers[HomeServerAuth.HEADER]

    private fun assertOldServerWasAsked() {
        val asked = homes.server.next()
        assertEquals("POST /auth/signout", "${asked.method} ${asked.target}")
        assertEquals(homes.nameOf(HOME), asked.headers["Host"])
        assertEquals("t-old", asked.token)
    }

    @Test
    fun `the server that gave it gets the old token though the settings name another one`() {
        answers()

        end()

        assertOldServerWasAsked()
    }

    @Test
    fun `at the same server the old token is sent, and not the new one`() {
        newHost = HomeServerHosts.app(HOME)
        answers()

        end()

        assertOldServerWasAsked()
    }

    @Test
    fun `a token that is dropped before anything is sent still ends its own sign-in`() {
        newHost = HomeServerHosts.app(HOME)
        newToken = "t-old"
        homes.lookingUp = { newToken = "" }
        answers()

        end()

        assertOldServerWasAsked()
    }

    @Test
    fun `led on to any other address, it goes there with no token at all`() {
        val places = mapOf(
            "the new home server" to homes.hostOf(OTHER),
            "a name that ends in the old one's" to "https://$LONGER:${homes.server.port}",
        )
        places.forEach { (what, place) ->
            answers(307, leadTo = "$place/auth/signout")
            answers()

            end()

            assertOldServerWasAsked()
            val led = homes.server.next()
            assertEquals(what, place, "https://${led.headers["Host"]}")
            assertNull(what, led.token)
        }
    }

    @Test
    fun `led on to another port or to plain http, it goes there with no token at all`() {
        val port = "https://${HomeServerHosts.app(HOME)}:${elsewhere.server.port}/auth/signout"
        val http = "http://${HomeServerHosts.app(HOME)}:${plain.port}/auth/signout"
        listOf(port to elsewhere.server, http to plain).forEach { (address, there) ->
            answers(307, leadTo = address)
            there.enqueue(MockResponse.Builder().code(204).build())

            end()

            assertOldServerWasAsked()
            assertNull(address, there.next().token)
        }
    }

    @Test
    fun `led on at its own server, it keeps its token`() {
        answers(307, leadTo = "${homes.hostOf(HOME)}/auth/signout")
        answers()

        end()

        repeat(2) { assertOldServerWasAsked() }
    }

    @Test
    fun `a server without https is never given it`() {
        plain.enqueue(MockResponse.Builder().code(204).build())

        end(HomeSignInClient(homes.client) { "http://${HomeServerHosts.app(it)}:${plain.port}" })

        assertNull(plain.next().token)
    }

    @Test
    fun `after a sign-out no other request can take a token to the old server`() {
        repeat(3) { answers() }
        end()
        assertOldServerWasAsked()

        val url = "${homes.hostOf(HOME)}/auth/signout"
        val byHand = Request.Builder().url(url).header(HomeServerAuth.HEADER, "t-old").build()
        listOf(Request.Builder().url(url).build(), byHand).forEach { request ->
            homes.client.newCall(request).execute().close()

            assertNull(homes.server.next().token)
        }
    }

    @Test
    fun `a server that never answers is given up, and the log names neither it nor the token`() {
        val over = CountDownLatch(1)
        homes.server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                over.await(30, TimeUnit.SECONDS)
                return MockResponse.Builder().code(204).build()
            }
        }

        try {
            runBlocking {
                withTimeout(5.seconds) {
                    HomeSignInClient(homes.client, 300.milliseconds, homes::hostOf).end(HOME, "t-old")
                }
            }
        } finally {
            over.countDown()
        }

        assertSaysNotReached()
    }

    @Test
    fun `a server that is not found is said to be not reached, and not by its name`() {
        homes.lookingUp = { throw UnknownHostException("No address for $it") }

        end()

        assertSaysNotReached()
    }

    private fun assertSaysNotReached() {
        val lines = synchronized(logged) { logged.toList() }
        assertTrue("$lines", lines.any { "not reached" in it })
        assertFalse("$lines", lines.any { HOME in it || "t-old" in it })
    }
}
