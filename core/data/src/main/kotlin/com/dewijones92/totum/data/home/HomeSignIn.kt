package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HomeServerHosts
import com.dewijones92.totum.common.Pkce
import java.net.URLEncoder
import java.security.MessageDigest

public data class PendingSignIn(
    val base: String,
    val state: String,
    val verifier: String,
    val startedAtMs: Long,
) {
    override fun toString(): String = "PendingSignIn(state=***, verifier=***, startedAtMs=$startedAtMs)"
}

public interface HomeSignInStore {
    public var pending: PendingSignIn?

    /** The server that has answered a sign-in with a code, so it is known to be new enough to always do so. */
    public var givesCodes: String?
}

public class InMemoryHomeSignInStore(
    override var pending: PendingSignIn? = null,
    override var givesCodes: String? = null,
) : HomeSignInStore

/** What the browser handed back in a `totum://auth` link. */
public data class SignInParts(val state: String, val code: String, val token: String, val key: String) {
    override fun toString(): String = "SignInParts(state=${state.isNotBlank()}, code=${code.isNotBlank()}, " +
        "token=${token.isNotBlank()}, key=${key.isNotBlank()})"
}

public sealed interface SignInLink {
    /** The link's code, to be swapped for the token with the verifier only this phone holds. */
    public class Swap(public val base: String, public val code: String, public val verifier: String) : SignInLink

    /** An older home server puts the token in the link itself. */
    public class Token(public val base: String, public val token: String, public val key: String) : SignInLink

    public data class Refused(val why: String) : SignInLink
}

/**
 * A sign-in to the home server, from the tap in Settings to the link the browser hands back.
 *
 * A link counts only while a sign-in started on this phone is waiting for one, and once (ADR 90).
 */
public class HomeSignIn(
    private val store: HomeSignInStore,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    /** Starts a sign-in to [base] and returns the page to open. */
    public fun begin(base: String, device: String): String {
        val server = base.trim()
        val started = PendingSignIn(server, Pkce.newState(), Pkce.newVerifier(), clock())
        store.pending = started
        val query = listOf(
            "device" to device,
            "state" to started.state,
            "challenge" to Pkce.challengeOf(started.verifier),
        ).joinToString("&") { (name, value) -> "$name=${encoded(value)}" }
        return "https://${HomeServerHosts.auth(server)}/?$query"
    }

    public fun arrived(link: SignInParts): SignInLink {
        val waiting = store.pending?.takeIf { clock() - it.startedAtMs in 0..WAITS_MS }
        val answer = when {
            waiting == null -> SignInLink.Refused(NOT_ASKED_FOR)
            link.code.isNotBlank() -> withACode(link, waiting)
            link.token.isBlank() -> SignInLink.Refused(NOT_ASKED_FOR)
            store.givesCodes == waiting.base -> SignInLink.Refused(SERVER_WENT_BACK)
            else -> SignInLink.Token(waiting.base, link.token, link.key)
        }
        if (answer !is SignInLink.Refused) store.pending = null
        Diag.log(
            "auth",
            "dewidebug a home server sign-in link arrived: $link waiting=${waiting != null} " +
                "-> ${answer::class.simpleName}",
        )
        return answer
    }

    private fun withACode(link: SignInParts, waiting: PendingSignIn): SignInLink {
        if (!same(link.state, waiting.state)) return SignInLink.Refused(NOT_ASKED_FOR)
        store.givesCodes = waiting.base
        return SignInLink.Swap(waiting.base, link.code, waiting.verifier)
    }

    private fun same(one: String, other: String): Boolean =
        MessageDigest.isEqual(one.toByteArray(Charsets.UTF_8), other.toByteArray(Charsets.UTF_8))

    private fun encoded(value: String): String = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")

    public companion object {
        public const val WAITS_MS: Long = 15 * 60_000L
        public const val NOT_ASKED_FOR: String =
            "🔒 No sign-in was waiting for that link. Start again from Settings, Home server."
        public const val SERVER_WENT_BACK: String =
            "⚠️ The home server answered with an older kind of sign-in. It needs updating."
    }
}
