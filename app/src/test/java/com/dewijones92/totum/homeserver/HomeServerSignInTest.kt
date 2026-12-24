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
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class HomeServerSignInTest {

    private val server = MockWebServer()
    private val store = InMemoryHomeSignInStore()
    private val preferences = InMemoryAppPreferences().apply { setHomeServer("home.example", "old-key") }
    private val told = mutableListOf<String>()

    @Before
    fun start() = server.start()

    @After
    fun stop() = server.close()

    private fun arriving(link: (state: String) -> SignInParts, begun: Boolean = true) = runBlocking {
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
    }

    private val signedInWith get() = preferences.settings.value.let { it.homeServerToken to it.prowlarrApiKey }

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
