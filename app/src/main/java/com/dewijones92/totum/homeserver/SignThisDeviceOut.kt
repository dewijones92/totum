package com.dewijones92.totum.homeserver

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration.Companion.seconds

/**
 * Ends the sign-in of the device in hand. That the home server forgets what it knew of it comes first, because nobody
 * listens to a device that has signed out. Then the server ends the sign-in. On a network that hangs, neither keeps
 * this device signed in for longer than [ANSWERS_WITHIN]: the question goes on by itself, and the token goes.
 */
internal suspend fun signThisDeviceOut(
    scope: CoroutineScope,
    forgetIt: suspend () -> Unit,
    signOut: suspend () -> Unit,
    dropTheToken: () -> Unit,
) {
    scope.asksBriefly("to forget this device", forgetIt)
    scope.asksBriefly("to end its sign-in", signOut)
    dropTheToken()
}

/** Launched, and not only timed: a call on a network that hangs does not listen to being cancelled. */
private suspend fun CoroutineScope.asksBriefly(what: String, ask: suspend () -> Unit) {
    val asking = launch { ask() }
    val inTime = withTimeoutOrNull(ANSWERS_WITHIN) { asking.join() } != null
    if (!inTime) Diag.log("devices", "dewidebug signing out without waiting for the home server $what")
}

private val ANSWERS_WITHIN = 3.seconds
