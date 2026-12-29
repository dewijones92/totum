package com.dewijones92.totum.data.home

import kotlinx.coroutines.test.runTest
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HomeSignInClientTest {

    private val server = MockWebServer()
    private val link = SignInLink.Swap("home.example", "code-1", "verifier-1")

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun client() = HomeSignInClient(OkHttpClient()) { server.url("/").toString().trimEnd('/') }

    private fun answers(code: Int, body: String) {
        server.enqueue(MockResponse.Builder().code(code).body(body).build())
    }

    @Test
    fun `the code and the verifier go in the body and the token comes back`() = runTest {
        answers(200, """{"token":"t-1","key":"k-1","device":"d-1"}""")

        val answer = client().swap(link)

        assertEquals(HomeAnswer.Ok(HomeSignedIn("t-1", "k-1")), answer)
        val request = server.takeRequest()
        assertEquals("POST /auth/exchange", "${request.method} ${request.target}")
        assertEquals("code=code-1&code_verifier=verifier-1", request.body!!.utf8())
    }

    @Test
    fun `a spent or old code asks for a new sign-in`() = runTest {
        answers(400, """{"error":"x"}""")

        assertEquals(HomeSignInClient.RAN_OUT, (client().swap(link) as HomeAnswer.No).reason)
    }

    @Test
    fun `an answer with no token is a refusal, not a sign-in`() = runTest {
        answers(200, "<html>Sign in</html>")
        answers(200, """{"token":""}""")

        repeat(2) { assertTrue(client().swap(link) is HomeAnswer.No) }
    }

    @Test
    fun `a server that cannot be reached says so`() = runTest {
        val unreachable = HomeSignInClient(OkHttpClient()) { "http://127.0.0.1:1" }

        assertTrue((unreachable.swap(link) as HomeAnswer.No).unreachable)
        unreachable.end("home.example", "t-1")
    }

    @Test
    fun `ending a sign-in names it by its own token`() = runTest {
        answers(204, "")

        client().end("home.example", "device-token")

        val request = server.takeRequest()
        assertEquals("POST /auth/signout", "${request.method} ${request.target}")
        assertEquals("device-token", request.headers["X-Totum-Token"])
    }
}
