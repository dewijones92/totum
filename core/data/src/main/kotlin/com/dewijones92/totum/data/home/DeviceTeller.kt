package com.dewijones92.totum.data.home

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Tells the home server about this device, when the app speaks with it anyway. It keeps no clock of its own.
 *
 * The home server cannot see who asks it, so this device looks itself up once in the list of sign-ins.
 */
public class DeviceTeller(
    private val sessions: SignedInDevicesApi,
    private val book: DeviceBookApi,
    private val token: () -> String,
    private val own: () -> String,
    public val facts: suspend () -> DeviceFacts,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val oneAtATime = Mutex()

    /** The token goes with the id that was found with it: with another token this is another sign-in. */
    private var found: Pair<String, String>? = null
    private var toldAtMs: Long? = null

    /** [now] is for a page that is looked at and a sign-in that has just begun. */
    public suspend fun tell(why: String, now: Boolean = false): Unit = oneAtATime.withLock {
        val asked = token()
        val lately = found?.first == asked && toldAtMs?.let { nowMs() - it < EVERY_MS } == true
        if (asked.isBlank() || (lately && !now)) return@withLock
        val signIn = signInOf(asked) ?: return@withLock
        val answer = book.tell(DeviceTold(signIn, own(), facts()))
        val heard = answer is HomeAnswer.Ok
        if (heard || (answer as? HomeAnswer.No)?.piTooOld == true) toldAtMs = nowMs()
        Diag.log(TAG, "dewidebug told the home server about this device ($why): heard=$heard")
    }

    /** To be called before this device signs itself out: afterwards nobody listens to it. */
    public suspend fun forget(): Unit = oneAtATime.withLock {
        val signIn = token().takeIf { it.isNotBlank() }?.let { signInOf(it) } ?: return@withLock
        val gone = book.forget(signIn) is HomeAnswer.Ok
        toldAtMs = null
        Diag.log(TAG, "dewidebug asked the home server to forget this device: $gone")
    }

    private suspend fun signInOf(asked: String): String? {
        found?.takeIf { it.first == asked }?.let { return it.second }
        val listed = (sessions.list() as? HomeAnswer.Ok)?.value ?: return null
        return listed.firstOrNull { it.isThisOne }?.id?.also { found = asked to it }
    }

    public companion object {
        public const val EVERY_MS: Long = 15 * 60_000L
        private const val TAG = "devices"
    }
}
