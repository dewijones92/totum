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
    /** The page to open in a browser. */
    fun begin(base: String, device: String): String = signIn.begin(base, device)

    fun arrived(link: SignInParts, tell: (String) -> Unit) {
        when (val answer = signIn.arrived(link)) {
            is SignInLink.Refused -> tell(answer.why)
            is SignInLink.Token -> keep(answer.base, HomeSignedIn(answer.token, answer.key))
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

    private fun keep(base: String, given: HomeSignedIn) {
        preferences.setHomeServer(base, given.key.ifBlank { preferences.settings.value.prowlarrApiKey })
        preferences.setHomeServerToken(given.token)
        Diag.log("auth", "signed in to the home server: $given")
    }
}
