package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Pkce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI
import java.net.URLDecoder

class HomeSignInTest {

    private val store = InMemoryHomeSignInStore()
    private var now = 1_000L
    private val signIn = HomeSignIn(store) { now }

    private fun begin(base: String = "home.example"): Map<String, String> =
        URI(signIn.begin(base, "Pixel 7 & co")).rawQuery.split('&').associate {
            it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), Charsets.UTF_8)
        }

    private fun code(state: String) = SignInParts(state = state, code = "c-1", token = "", key = "")

    private val oldLink = SignInParts(state = "", code = "", token = "t-1", key = "k-1")

    @Test
    fun `the page is the server's sign-in host, with the device, the state and the challenge of the verifier`() {
        val query = begin()

        assertEquals("totumauth.home.example", URI(signIn.begin("home.example", "x")).host)
        assertEquals("Pixel 7 & co", query["device"])
        assertEquals(setOf("device", "state", "challenge"), query.keys)
    }

    @Test
    fun `a space the keyboard left after the address is not part of the page opened`() {
        assertEquals("totumauth.home.example", URI(signIn.begin(" home.example ", "x")).host)
    }

    @Test
    fun `a link with the state this phone made is swapped with its own verifier`() {
        val query = begin()

        val link = signIn.arrived(code(query.getValue("state"))) as SignInLink.Swap

        assertEquals("home.example", link.base)
        assertEquals("c-1", link.code)
        assertEquals(query["challenge"], Pkce.challengeOf(link.verifier))
    }

    @Test
    fun `a link counts once`() {
        val state = begin().getValue("state")
        signIn.arrived(code(state))

        assertEquals(SignInLink.Refused(HomeSignIn.NOT_ASKED_FOR), signIn.arrived(code(state)))
    }

    @Test
    fun `with no sign-in started, neither kind of link counts`() {
        assertTrue(signIn.arrived(code("anything")) is SignInLink.Refused)
        assertTrue(signIn.arrived(oldLink) is SignInLink.Refused)
    }

    @Test
    fun `a link with another state is refused and the real one still counts after it`() {
        val state = begin().getValue("state")

        assertTrue(signIn.arrived(code("someone-else")) is SignInLink.Refused)
        assertNotNull(store.pending)
        assertTrue(signIn.arrived(code(state)) is SignInLink.Swap)
    }

    @Test
    fun `a sign-in stops waiting after fifteen minutes`() {
        val state = begin().getValue("state")
        now += HomeSignIn.WAITS_MS + 1

        assertTrue(signIn.arrived(code(state)) is SignInLink.Refused)
        assertTrue(signIn.arrived(oldLink) is SignInLink.Refused)
    }

    @Test
    fun `an older server's link with the token counts while a sign-in waits, and once`() {
        begin()

        val link = signIn.arrived(oldLink) as SignInLink.Token

        assertEquals(listOf("home.example", "t-1", "k-1"), listOf(link.base, link.token, link.key))
        assertNull(store.pending)
        assertTrue(signIn.arrived(oldLink) is SignInLink.Refused)
    }

    @Test
    fun `a server that has answered with a code is held to it, and another server is not`() {
        signIn.arrived(code(begin().getValue("state")))

        begin()
        assertEquals(SignInLink.Refused(HomeSignIn.SERVER_WENT_BACK), signIn.arrived(oldLink))
        begin("other.example")
        assertTrue(signIn.arrived(oldLink) is SignInLink.Token)
    }

    @Test
    fun `nothing that prints a sign-in shows its values`() {
        val query = begin()
        val printed = listOf(store.pending, code(query.getValue("state")), oldLink, HomeSignedIn("t-1", "k-1"))
            .joinToString()

        listOf(query.getValue("state"), store.pending!!.verifier, "c-1", "t-1", "k-1").forEach {
            assertFalse(it, printed.contains(it))
        }
    }
}
