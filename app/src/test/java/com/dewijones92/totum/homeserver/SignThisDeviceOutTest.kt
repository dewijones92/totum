package com.dewijones92.totum.homeserver

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SignThisDeviceOutTest {

    private val did = mutableListOf<String>()

    private suspend fun TestScope.signOut(forgetTakesMs: Long, signOutTakesMs: Long = 0) = signThisDeviceOut(
        scope = backgroundScope,
        forgetIt = {
            delay(forgetTakesMs)
            did += "forgotten"
        },
        signOut = {
            delay(signOutTakesMs)
            did += "signed out"
        },
        dropTheToken = { did += "no token" },
    )

    @Test
    fun `the home server forgets the device first, while it still listens to it`() = runTest {
        signOut(forgetTakesMs = 200)

        assertEquals(listOf("forgotten", "signed out", "no token"), did)
    }

    @Test
    fun `on a network that hangs the token waits three seconds and no more`() = runTest {
        signOut(forgetTakesMs = 60_000)

        assertEquals(listOf("signed out", "no token"), did)
        assertEquals(3_000L, currentTime)
    }

    @Test
    fun `a server that never says that the sign-in has ended does not keep the token here`() = runTest {
        signOut(forgetTakesMs = 60_000, signOutTakesMs = 180_000)

        assertEquals(listOf("no token"), did)
        assertEquals("three seconds for each of the two", 6_000L, currentTime)
    }
}
