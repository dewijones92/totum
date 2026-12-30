package com.dewijones92.totum.homeserver

import com.dewijones92.totum.common.HomeServerAuth
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.data.home.HomeSignIn
import com.dewijones92.totum.data.home.HomeSignInClient
import com.dewijones92.totum.data.home.InMemoryHomeSignInStore
import com.dewijones92.totum.data.home.SignInParts
import com.dewijones92.totum.data.testing.HomesOverTls
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.InMemoryAppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds

class HomeServerSignInTest {

    /** Every home server there is, under its own name, and asked through the app's own gate for tokens. */
    private val homes = HomesOverTls()
    private val server = homes.server
    private val store = InMemoryHomeSignInStore()
    private val preferences = InMemoryAppPreferences().apply { setHomeServer("home.example", "old-key") }
    private val told = mutableListOf<String>()
    private val operations = Operations()

    @Before
    fun start() {
        homes.start()
        HomeServerAuth.use(
            host = { HomeServerHosts.app(preferences.settings.value.homeServerBase) },
            token = { preferences.settings.value.homeServerToken },
        )
    }

    @After
    fun stop() {
        HomeServerAuth.use(host = { null }, token = { "" })
        homes.close()
    }

    private fun signIn(act: suspend (HomeServerSignIn) -> Unit): HomeServerSignIn = runBlocking {
        val scope = CoroutineScope(coroutineContext + Job())
        val client = HomeSignInClient(homes.client, hostOf = homes::hostOf)
        val signIn = HomeServerSignIn(HomeSignIn(store), client, preferences, operations, scope, "Signing in")
        act(signIn)
        val launched = scope.coroutineContext[Job]!!.children
        while (launched.any()) launched.toList().joinAll()
        signIn
    }

    private fun arriving(link: (state: String) -> SignInParts, begun: Boolean = true): HomeServerSignIn = signIn {
        if (begun) it.begin("home.example", "Pixel 7")
        it.arrived(link(store.pending?.state.orEmpty())) { why -> told += why }
    }

    private fun assertEnded(token: String, at: String) {
        val ended = next()
        assertEquals("POST /auth/signout", "${ended.method} ${ended.target}")
        assertEquals(token, ended.headers["X-Totum-Token"])
        assertEquals(homes.nameOf(at), ended.headers["Host"])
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
        assertEnded("t-old", at = "home.example")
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
    fun `an old server that does not answer keeps nobody waiting`() {
        preferences.setHomeServer("other.example", "old-key")
        preferences.setHomeServerToken("t-old")
        val asked = CountDownLatch(1)
        val over = CountDownLatch(1)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.target != "/auth/signout") {
                    return MockResponse.Builder().body("""{"token":"t-1","key":"k-1"}""").build()
                }
                asked.countDown()
                over.await(30, TimeUnit.SECONDS)
                return MockResponse.Builder().code(204).build()
            }
        }

        signIn {
            it.begin("home.example", "Pixel 7")
            it.arrived(SignInParts(store.pending?.state.orEmpty(), code = "c-1", token = "", key = "")) {}
            try {
                withTimeout(5.seconds) {
                    preferences.settings.first { now -> now.homeServerToken == "t-1" }
                    operations.running.first { running -> running.isEmpty() }
                }
                assertTrue("the old one was asked", withContext(Dispatchers.IO) { asked.await(10, TimeUnit.SECONDS) })
            } finally {
                over.countDown()
            }
        }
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
    fun `another address ends the sign-in at the server before it, and there only`() {
        preferences.setHomeServerToken("t-old")
        server.enqueue(MockResponse.Builder().code(204).build())

        signIn { it.moveTo("other.example", "old-key") }

        assertEquals("" to "old-key", signedInWith)
        assertEquals("other.example", preferences.settings.value.homeServerBase)
        assertEnded("t-old", at = "home.example")
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `the same address, or one typed while signed out, ends nothing`() {
        preferences.setHomeServerToken("t-old")
        signIn { it.moveTo(" Home.example ", "new-key") }
        assertEquals("t-old" to "new-key", signedInWith)

        preferences.setHomeServerToken("")
        signIn { it.moveTo("other.example", "new-key") }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a new sign-in at another server ends the old one where it was given`() {
        preferences.setHomeServer("other.example", "old-key")
        preferences.setHomeServerToken("t-old")
        server.enqueue(MockResponse.Builder().body("""{"token":"t-1","key":"k-1"}""").build())
        server.enqueue(MockResponse.Builder().code(204).build())

        arriving({ SignInParts(state = it, code = "c-1", token = "", key = "") })

        assertEquals("t-1" to "k-1", signedInWith)
        next()
        assertEnded("t-old", at = "other.example")
    }

    @Test
    fun `signing out asks the server that gave the sign-in, and nobody when there is none`() {
        signIn { it.end() }
        assertEquals(0, server.requestCount)

        preferences.setHomeServerToken("t-1")
        server.enqueue(MockResponse.Builder().code(204).build())
        signIn { it.end() }

        assertEnded("t-1", at = "home.example")
    }

    @Test
    fun `a part that was built with the old address is not given the token of the new server`() {
        preferences.setHomeServerToken("t-1")
        assertEquals("t-1", preferences.settings.value.tokenAt(" Home.example "))

        preferences.setHomeServer("other.example", "old-key")
        preferences.setHomeServerToken("t-2")

        assertEquals("", preferences.settings.value.tokenAt("home.example"))
        assertEquals("t-2", preferences.settings.value.tokenAt("other.example"))
    }

    @Test
    fun `a part that keeps its address asks for the token of that address`() {
        val asks = listOf("di/AppContainer.kt", "ai/AiFeatures.kt").flatMap { file ->
            File("src/main/java/com/dewijones92/totum/$file").readLines()
                .filter { "settings.value.homeServerToken" in it }.map { it.trim() }
        }

        assertEquals(
            "JellyfinResumeStore compares it to see a new sign-in, and sends it nowhere. My devices and what a phone " +
                "says to a device it controls read the address on every call too. Anything else uses tokenAt(base)",
            listOf(
                "signIn = { appPreferences.settings.value.homeServerToken },",
                "val token = { appPreferences.settings.value.homeServerToken }",
                "val relay = FamilyRelayClient(httpClient, base) { appPreferences.settings.value.homeServerToken }",
            ),
            asks,
        )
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
