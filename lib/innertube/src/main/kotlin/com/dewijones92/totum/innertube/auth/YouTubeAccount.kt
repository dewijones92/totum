package com.dewijones92.totum.innertube.auth

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import java.security.MessageDigest

/**
 * The one object the app talks to about "the signed-in YouTube account":
 * runs sign-ins (persisting the outcome), signs out, and hands every
 * InnerTube call a live access token — transparently refreshing a stale one.
 */
public class YouTubeAccount(
    private val auth: YouTubeAuth,
    private val store: TokenStore,
    private val nowEpochSeconds: () -> Long = { System.currentTimeMillis() / MILLIS_PER_SECOND },
    /**
     * Run whenever the account goes away, so whatever else is scoped to it can be dropped.
     *
     * Here rather than at the sign-out button because there are **two** ways to lose an account
     * and only one of them is a button: a refresh answered `invalid_grant` clears the store from
     * inside [accessToken], with nothing in the UI involved. Anything wired to the button alone
     * would survive a revoked token and go on being compared against the next account's.
     */
    private val onSignedOut: suspend () -> Unit = {},
) {

    /** A [DeviceLogin] run whose success is persisted to the [TokenStore]. */
    public fun signIn(): Flow<DeviceLoginEvent> = DeviceLogin(auth).start()
        .onEach { event ->
            if (event is DeviceLoginEvent.Succeeded) store.save(event.tokens)
        }

    public suspend fun signOut() {
        store.clear()
        onSignedOut()
    }

    public suspend fun isSignedIn(): Boolean = store.load() != null

    /**
     * An opaque stamp of the session currently holding the slot: a hash of its
     * refresh token, never the token itself. Two stamps are equal only while
     * the same sign-in session holds the slot, so a caller doing slow work can
     * afterwards ask "is this still the account I started with?" — and a list
     * or a document can be stamped with the session that produced it —
     * without any credential leaving this class. Null when signed out.
     */
    public suspend fun sessionStamp(): String? =
        store.load()?.refreshToken?.value?.let { refresh ->
            MessageDigest.getInstance("SHA-256")
                .digest(refresh.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }

    /**
     * The access token every authenticated call starts from. Refreshes (and
     * re-persists) when within [EXPIRY_MARGIN_SECONDS] of expiry so a token
     * can't lapse mid-request; a dead grant clears the store — the user is
     * signed out and must pair again.
     *
     * The refresh waits on the provider, and the session can change underneath
     * the wait — a sign-out, or a different account signing in. So the outcome
     * is only persisted if the slot still holds the session it was fetched
     * for: writing renewed tokens back unconditionally would resurrect the
     * replaced account over its successor, and clearing on a revocation would
     * sign the successor out for the old account's dead grant. A call whose
     * session was replaced mid-refresh is simply answered [AccessTokenResult.SignedOut]:
     * the session it started for is gone, and the next call serves the new one.
     */
    public suspend fun accessToken(): AccessTokenResult {
        val tokens = store.load() ?: return AccessTokenResult.SignedOut
        if (!tokens.isExpired(nowEpochSeconds() + EXPIRY_MARGIN_SECONDS)) {
            return AccessTokenResult.Available(tokens.accessToken)
        }
        return when (val refreshed = auth.refreshTokens(tokens)) {
            is TokenRefreshResult.Refreshed -> {
                if (store.load()?.refreshToken == tokens.refreshToken) {
                    store.save(refreshed.tokens)
                    AccessTokenResult.Available(refreshed.tokens.accessToken)
                } else {
                    AccessTokenResult.SignedOut
                }
            }
            TokenRefreshResult.Revoked -> {
                if (store.load()?.refreshToken == tokens.refreshToken) {
                    store.clear()
                    onSignedOut()
                }
                AccessTokenResult.SignedOut
            }
            is TokenRefreshResult.Failure -> AccessTokenResult.Failure(refreshed.detail)
        }
    }

    private companion object {
        const val EXPIRY_MARGIN_SECONDS = 60L
    }
}

public sealed interface AccessTokenResult {
    public data class Available(val token: AccessToken) : AccessTokenResult
    public data object SignedOut : AccessTokenResult
    public data class Failure(val detail: String) : AccessTokenResult
}
