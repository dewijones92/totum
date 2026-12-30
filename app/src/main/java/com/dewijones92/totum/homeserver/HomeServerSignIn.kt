package com.dewijones92.totum.homeserver

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeAnswer
import com.dewijones92.totum.data.home.HomeSignIn
import com.dewijones92.totum.data.home.HomeSignInClient
import com.dewijones92.totum.data.home.HomeSignedIn
import com.dewijones92.totum.data.home.SignInLink
import com.dewijones92.totum.data.home.SignInParts
import com.dewijones92.totum.operations.OperationEnd
import com.dewijones92.totum.operations.OperationKind
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.settings.AppPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Signs this phone in to the home server and stores what it is given. */
class HomeServerSignIn(
    private val signIn: HomeSignIn,
    private val client: HomeSignInClient,
    private val preferences: AppPreferences,
    private val operations: Operations,
    private val scope: CoroutineScope,
    private val label: String,
) {
    /** The page to open in a browser. It holds the name of this [device], so it is never logged. */
    fun begin(base: String, device: String): String = signIn.begin(base, device)

    fun arrived(link: SignInParts, tell: (String) -> Unit) {
        when (val answer = signIn.arrived(link)) {
            is SignInLink.Refused -> tell(answer.why)
            is SignInLink.Token -> scope.launch { keep(answer.base, HomeSignedIn(answer.token, answer.key)) }
            is SignInLink.Swap -> scope.launch { swap(answer, tell) }
        }
    }

    private suspend fun swap(link: SignInLink.Swap, tell: (String) -> Unit) {
        operations.track("home-sign-in", OperationKind.TASK, label) {
            when (val answer = client.swap(link)) {
                is HomeAnswer.Ok -> OperationEnd.Done(1).also { keep(link.base, answer.value) }
                is HomeAnswer.No -> OperationEnd.Failed(answer.reason).also { tell(answer.reason) }
            }
        }
    }

    private val replaced = MutableStateFlow(0)

    /** Counts the old sign-ins of this device that were ended for a new one, so that a list of them is read again. */
    val replacedSignIns: StateFlow<Int> = replaced.asStateFlow()

    /** The new one is saved first, and nothing waits for the end of the old one: its server may be gone. */
    private suspend fun keep(base: String, given: HomeSignedIn) {
        val before = preferences.settings.value
        preferences.setHomeServer(base, given.key.ifBlank { preferences.settings.value.prowlarrApiKey })
        preferences.setHomeServerToken(given.token)
        Diag.log("auth", "signed in to the home server: $given")
        endTheOneBefore(before, given)
    }

    /**
     * The server replaces a sign-in only by one of the same name. Under a new name this device's old one would stay on
     * the list for a month as a device nobody has. Its own server is asked, also when the new one is from another.
     */
    private fun endTheOneBefore(before: AppPreferences.Settings, given: HomeSignedIn) {
        val old = before.homeServerToken
        if (old.isBlank() || old == given.token) return
        scope.launch {
            client.end(before.homeServerBase, old)
            replaced.update { it + 1 }
        }
    }

    /**
     * Keeps an address that was typed. With another one the sign-in at the server before it ends there too, because
     * from here nobody could end it any more.
     */
    fun moveTo(base: String, prowlarrApiKey: String) {
        val before = preferences.settings.value
        preferences.setHomeServer(base, prowlarrApiKey)
        if (before.homeServerToken.isBlank() || preferences.settings.value.homeServerToken.isNotBlank()) return
        Diag.log("auth", "dewidebug another home server was set, so the sign-in at the one before is ended there")
        scope.launch { client.end(before.homeServerBase, before.homeServerToken) }
    }

    /** Ends the sign-in of this device at the server that gave it. */
    suspend fun end() {
        val now = preferences.settings.value
        if (now.homeServerToken.isNotBlank()) client.end(now.homeServerBase, now.homeServerToken)
    }
}
