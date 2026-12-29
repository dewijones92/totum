package com.dewijones92.totum.homeserver

import com.dewijones92.totum.data.home.HomeSignIn
import com.dewijones92.totum.data.home.HomeSignInClient
import com.dewijones92.totum.data.home.InMemoryHomeSignInStore
import com.dewijones92.totum.data.home.SignInParts
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.InMemoryAppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

class HomeServerSignInTest {

    private val server = MockWebServer()
    private val store = InMemoryHomeSignInStore()
    private val preferences = InMemoryAppPreferences().apply { setHomeServer("home.example", "old-key") }
    private val told = mutableListOf<String>()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun arriving(link: (state: String) -> SignInParts, begun: Boolean = true): HomeServerSignIn = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val signIn = HomeServerSignIn(
            HomeSignIn(store),
            HomeSignInClient(OkHttpClient()) { server.url("/").toString().trimEnd('/') },
            preferences,
            Operations(),
            scope,
            "Signing in",
        )
        if (begun) signIn.begin("home.example", "Pixel 7")
        signIn.arrived(link(store.pending?.state.orEmpty())) { told += it }
        scope.coroutineContext[Job]!!.children.toList().joinAll()
        signIn
    }

    private val signedInWith get() = preferences.settings.value.let { it.homeServerToken to it.prowlarrApiKey }

    /** With an end to it: a request that never comes must be a red test and not one that hangs. */
    private fun next(): RecordedRequest = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS)) { "no request came" }

    @Test
    fun `a sign-in started here ends with the token and the key it was given`() {
        server.enqueue(MockResponse.Builder().body("""{"token":"t-1","key":"k-1"}""").build())

        arriving({ SignInParts(state = it, code = "c-1", token = "", key = "") })

        assertEquals("t-1" to "k-1", signedInWith)
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `an older home server's link still signs in, and keeps the key when it brings none`() {
        arriving({ SignInParts(state = "", code = "", token = "t-2", key = "") })

        assertEquals("t-2" to "old-key", signedInWith)
    }

    @Test
    fun `signing in again ends this phone's own old sign-in, with the old token`() {
        preferences.setHomeServerToken("t-old")
        server.enqueue(MockResponse.Builder().body("""{"token":"t-1","key":"k-1"}""").build())
        server.enqueue(MockResponse.Builder().code(204).build())

        arriving({ SignInParts(state = it, code = "c-1", token = "", key = "") })

        assertEquals("t-1" to "k-1", signedInWith)
        next()
        val ended = next()
        assertEquals("POST /auth/signout", "${ended.method} ${ended.target}")
        assertEquals("t-old", ended.headers["X-Totum-Token"])
    }

    @Test
    fun `the new sign-in is saved before the old one is asked to end`() {
        preferences.setHomeServerToken("t-old")
        var savedThen: String? = null
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.target != "/auth/signout") {
                    return MockResponse.Builder().body("""{"token":"t-1","key":"k-1"}""").build()
                }
                savedThen = preferences.settings.value.homeServerToken
                return MockResponse.Builder().code(204).build()
            }
        }

        val signIn = arriving({ SignInParts(state = it, code = "c-1", token = "", key = "") })

        assertEquals("t-1", savedThen)
        assertEquals("a list that is open is read again", 1, signIn.replacedSignIns.value)
    }

    @Test
    fun `an old sign-in the server has replaced already does not spoil the new one`() {
        preferences.setHomeServerToken("t-old")
        server.enqueue(MockResponse.Builder().body("""{"token":"t-1","key":"k-1"}""").build())
        server.enqueue(MockResponse.Builder().code(401).build())

        arriving({ SignInParts(state = it, code = "c-1", token = "", key = "") })

        assertEquals("t-1" to "k-1", signedInWith)
        assertEquals(emptyList<String>(), told)
    }

    @Test
    fun `a sign-in at another home server does not send it the token of the one before`() {
        preferences.setHomeServer("other.example", "old-key")
        preferences.setHomeServerToken("t-old")
        // As the settings do it: the new address is kept before the browser opens.
        preferences.setHomeServer("home.example", "old-key")
        assertEquals("the old token is for nobody else", "" to "old-key", signedInWith)
        server.enqueue(MockResponse.Builder().body("""{"token":"t-1","key":"k-1"}""").build())

        arriving({ SignInParts(state = it, code = "c-1", token = "", key = "") })

        assertEquals("t-1" to "k-1", signedInWith)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `the same address typed once more keeps the sign-in`() {
        preferences.setHomeServerToken("t-old")

        preferences.setHomeServer(" Home.example ", "new-key")

        assertEquals("t-old" to "new-key", signedInWith)
    }

    @Test
    fun `a link nobody here asked for changes nothing and says so`() {
        arriving({ SignInParts(state = "", code = "", token = "t-3", key = "k-3") }, begun = false)

        assertEquals("" to "old-key", signedInWith)
        assertEquals(listOf(HomeSignIn.NOT_ASKED_FOR), told)
    }

    @Test
    fun `a code the server no longer takes leaves the phone as it was and says so`() {
        server.enqueue(MockResponse.Builder().code(400).build())

        arriving({ SignInParts(state = it, code = "c-1", token = "", key = "") })

        assertEquals("" to "old-key", signedInWith)
        assertEquals(listOf(HomeSignInClient.RAN_OUT), told)
    }
}
