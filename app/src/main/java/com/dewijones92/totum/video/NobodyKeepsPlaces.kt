package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag

/**
 * The home server said that it has nobody to keep places for. That stays so until somebody sets it up, so each item
 * asks once and the pushes wait. Held in memory, for one sign-in and for [askAgainMs] at most: an app start or a new
 * sign-in asks again, and somebody who sets it up meanwhile need do nothing on the phone.
 */
internal class NobodyKeepsPlaces(
    private val signIn: () -> String,
    private val clock: () -> Long,
    private val askAgainMs: Long,
) {

    private class Said(val to: String, val atMs: Long, val askedFor: MutableSet<String>)

    private var said: Said? = null

    @Synchronized
    fun isKnown(): Boolean = current() != null

    /** An item counts as asked only once the home server has answered for it. */
    @Synchronized
    fun mayAskFor(jellyfinId: String): Boolean = current()?.let { jellyfinId !in it.askedFor } ?: true

    @Synchronized
    fun told(jellyfinId: String, reason: String) {
        val known = current()
        if (known != null) {
            known.askedFor += jellyfinId
            return
        }
        said = Said(signIn(), clock(), mutableSetOf(jellyfinId))
        Diag.warn(
            JellyfinResumeStore.TAG,
            "$jellyfinId: the home server keeps no places, so they wait on this phone: $reason. " +
                "Asked again once for each other item, in ${askAgainMs / MS_PER_MIN} min, after a new sign-in, " +
                "and when the app starts",
        )
    }

    @Synchronized
    fun over() {
        if (said == null) return
        said = null
        Diag.log(JellyfinResumeStore.TAG, "the home server keeps places now, so the ones that wait are sent")
    }

    private fun current(): Said? = said?.takeIf { it.to == signIn() && clock() - it.atMs < askAgainMs }

    private companion object {
        const val MS_PER_MIN = 60_000L
    }
}
