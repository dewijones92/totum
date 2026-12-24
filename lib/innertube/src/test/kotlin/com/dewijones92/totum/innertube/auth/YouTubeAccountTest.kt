package com.dewijones92.totum.innertube.auth

import com.dewijones92.totum.innertube.auth.fake.FakeYouTubeAuth
import com.dewijones92.totum.innertube.auth.fake.InMemoryTokenStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class YouTubeAccountTest {

    private val auth = FakeYouTubeAuth()
    private val store = InMemoryTokenStore()
    private var signedOutTimes = 0
    private val account = YouTubeAccount(
        auth,
        store,
        nowEpochSeconds = { NOW },
        onSignedOut = { signedOutTimes++ },
    )

    /**
     * There are TWO ways to lose an account and only one is a button, so anything scoped to the
     * account has to hear about both. A revoked refresh token clears the store from inside
     * [YouTubeAccount.accessToken] with no UI involved; something wired to the sign-out screen
     * alone would go on comparing the old account's figures against the next account's.
     */
    @Test
    fun `signing out says so`() = runTest {
        store.save(FRESH)

        account.signOut()

        assertEquals(1, signedOutTimes)
    }

    @Test
    fun `a revoked refresh token says so too`() = runTest {
        store.save(STALE)
        auth.refreshResult = TokenRefreshResult.Revoked

        assertEquals(AccessTokenResult.SignedOut, account.accessToken())
        assertEquals("a dead grant is a sign-out, and must be announced as one", 1, signedOutTimes)
    }

    @Test
    fun `a successful sign-in is persisted`() = runTest {
        auth.pollResults.add(TokenPollResult.Authorized(FRESH))

        account.signIn().toList()

        assertEquals(FRESH, store.load())
        assertTrue(account.isSignedIn())
    }

    @Test
    fun `a failed sign-in persists nothing`() = runTest {
        auth.pollResults.add(TokenPollResult.Denied)

        account.signIn().toList()

        assertNull(store.load())
        assertFalse(account.isSignedIn())
    }

    @Test
    fun `sign-out clears the store`() = runTest {
        store.save(FRESH)

        account.signOut()

        assertFalse(account.isSignedIn())
    }

    @Test
    fun `a live token is served without touching the network`() = runTest {
        store.save(FRESH)

        val result = account.accessToken()

        assertEquals(AccessTokenResult.Available(FRESH.accessToken), result)
    }

    @Test
    fun `a stale token is refreshed and the refresh persisted`() = runTest {
        store.save(STALE)
        val renewed = FRESH.copy(accessToken = AccessToken("renewed"))
        auth.refreshResult = TokenRefreshResult.Refreshed(renewed)

        val result = account.accessToken()

        assertEquals(AccessTokenResult.Available(AccessToken("renewed")), result)
        assertEquals(renewed, store.load())
    }

    @Test
    fun `a token expiring within the safety margin is treated as stale`() = runTest {
        store.save(FRESH.copy(expiresAtEpochSeconds = NOW + 30))
        auth.refreshResult = TokenRefreshResult.Refreshed(FRESH)

        val result = account.accessToken()

        assertEquals(AccessTokenResult.Available(FRESH.accessToken), result)
    }

    @Test
    fun `a revoked grant signs the user out`() = runTest {
        store.save(STALE)
        auth.refreshResult = TokenRefreshResult.Revoked

        val result = account.accessToken()

        assertEquals(AccessTokenResult.SignedOut, result)
        assertNull(store.load())
    }

    @Test
    fun `a refresh failure is surfaced but keeps the sign-in`() = runTest {
        store.save(STALE)
        auth.refreshResult = TokenRefreshResult.Failure("offline")

        val result = account.accessToken()

        assertEquals(AccessTokenResult.Failure("offline"), result)
        assertEquals(STALE, store.load())
    }

    @Test
    fun `no tokens means signed out`() = runTest {
        assertEquals(AccessTokenResult.SignedOut, account.accessToken())
    }

    @Test
    fun `the session stamp follows the session in the slot`() = runTest {
        assertNull(account.sessionStamp())

        store.save(FRESH)
        val stamp = account.sessionStamp()
        assertEquals("the same session stamps the same", stamp, account.sessionStamp())
        assertFalse("the stamp is a hash, never a credential", stamp == FRESH.refreshToken.value)
        assertFalse(stamp == FRESH.accessToken.value)

        store.save(FRESH.copy(refreshToken = RefreshToken("someone-else")))
        assertFalse("a different session stamps differently", stamp == account.sessionStamp())

        store.clear()
        assertNull(account.sessionStamp())
    }

    /** A refresh that only answers once the test opens the gate, so the session can change mid-refresh. */
    private class GatedAuth(
        private val gate: CompletableDeferred<Unit>,
        private val result: TokenRefreshResult,
    ) : YouTubeAuth {
        override suspend fun requestDeviceAuthorization(): DeviceAuthorizationResult = error("not used")

        override suspend fun pollForTokens(deviceCode: DeviceCode): TokenPollResult = error("not used")

        override suspend fun refreshTokens(tokens: OAuthTokens): TokenRefreshResult {
            gate.await()
            return result
        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a refresh that lands after the session changed is not persisted`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val renewed = FRESH.copy(accessToken = AccessToken("renewed"))
        val gated = YouTubeAccount(
            GatedAuth(gate, TokenRefreshResult.Refreshed(renewed)),
            store,
            nowEpochSeconds = { NOW },
            onSignedOut = { signedOutTimes++ },
        )
        store.save(STALE)

        val pending = async { gated.accessToken() }
        runCurrent()
        store.save(SUCCESSOR) // a different account signs in while the provider is answering
        gate.complete(Unit)

        assertEquals(AccessTokenResult.SignedOut, pending.await())
        assertEquals(
            "the renewed tokens belong to the replaced session and must not overwrite its successor",
            SUCCESSOR,
            store.load(),
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a revocation that lands after the session changed does not sign the successor out`() = runTest {
        val gate = CompletableDeferred<Unit>()
        val gated = YouTubeAccount(
            GatedAuth(gate, TokenRefreshResult.Revoked),
            store,
            nowEpochSeconds = { NOW },
            onSignedOut = { signedOutTimes++ },
        )
        store.save(STALE)

        val pending = async { gated.accessToken() }
        runCurrent()
        store.save(SUCCESSOR)
        gate.complete(Unit)

        assertEquals(AccessTokenResult.SignedOut, pending.await())
        assertEquals(
            "the dead grant was the old session's; the successor's sign-in survives it",
            SUCCESSOR,
            store.load(),
        )
        assertEquals("and the successor is not announced as signed out", 0, signedOutTimes)
    }

    private companion object {
        const val NOW = 1_000_000L
        val FRESH = OAuthTokens(AccessToken("at"), RefreshToken("rt"), expiresAtEpochSeconds = NOW + 3_600)
        val STALE = OAuthTokens(AccessToken("old"), RefreshToken("rt"), expiresAtEpochSeconds = NOW - 1)
        val SUCCESSOR = OAuthTokens(
            AccessToken("successor"),
            RefreshToken("rt-successor"),
            expiresAtEpochSeconds = NOW + 3_600,
        )
    }
}
