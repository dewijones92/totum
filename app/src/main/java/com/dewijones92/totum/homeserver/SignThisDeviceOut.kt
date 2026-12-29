package com.dewijones92.totum.homeserver

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * Ends the sign-in of the device in hand. That the home server forgets what it knew of it comes first, because nobody
 * listens to a device that has signed out. It is a courtesy all the same, and on a network that hangs the token does
 * not wait for it for longer than [FORGETS_WITHIN].
 */
internal suspend fun signThisDeviceOut(
    scope: CoroutineScope,
    forgetIt: suspend () -> Unit,
    signOut: suspend () -> Unit,
    dropTheToken: () -> Unit,
) {
    val forgetting = scope.launch { forgetIt() }
    val inTime = withTimeoutOrNull(FORGETS_WITHIN) { forgetting.join() } != null
    if (!inTime) Diag.log("devices", "dewidebug signing out without waiting for the home server to forget this device")
    signOut()
    dropTheToken()
}

private val FORGETS_WITHIN = 3.seconds
