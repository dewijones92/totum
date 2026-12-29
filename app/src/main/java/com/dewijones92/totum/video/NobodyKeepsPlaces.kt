package com.dewijones92.totum.video

import com.dewijones92.totum.common.Diag

/**
 * The home server said that it has nobody to keep places for. That stays so until somebody sets it up, so each item
 * asks once and the pushes wait. Held in memory and for one sign-in: an app start or a new sign-in asks again.
 */
internal class NobodyKeepsPlaces(private val signIn: () -> String) {

    private class Said(val to: String, val askedFor: MutableSet<String>)

    private var said: Said? = null

    @Synchronized
    fun isKnown(): Boolean = current() != null

    @Synchronized
    fun mayAskFor(jellyfinId: String): Boolean = current()?.askedFor?.add(jellyfinId) ?: true

    @Synchronized
    fun told(jellyfinId: String, reason: String) {
        val known = current()
        if (known != null) {
            known.askedFor += jellyfinId
            return
        }
        said = Said(signIn(), mutableSetOf(jellyfinId))
        Diag.warn(
            JellyfinResumeStore.TAG,
            "$jellyfinId: the home server keeps no places, so they wait on this phone: $reason. " +
                "Asked again once for each other item, after a new sign-in, and when the app starts",
        )
    }

    @Synchronized
    fun over() {
        if (said == null) return
        said = null
        Diag.log(JellyfinResumeStore.TAG, "the home server keeps places now, so the ones that wait are sent")
    }

    private fun current(): Said? = said?.takeIf { it.to == signIn() }
}
