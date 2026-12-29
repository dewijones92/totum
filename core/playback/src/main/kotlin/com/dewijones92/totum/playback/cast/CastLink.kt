package com.dewijones92.totum.playback.cast

/**
 * Tells a Cast session that somebody ended in Totum from one that went away by itself. The framework says "ending"
 * only for the first: from its own dialog, the kid lock or a choice of another device. A session that was ended on the
 * TV or by another phone, and one whose link broke, is over without it (ADR 336).
 */
internal class CastLink {
    private var isEndedHere = false
    private var brokeOff = false

    fun starts() {
        isEndedHere = false
        brokeOff = false
    }

    fun endsHere() {
        isEndedHere = true
    }

    /** Whether this is the link that broke for a moment, and not a new one. The TV may have played all the while. */
    fun isBack(): Boolean = brokeOff.also { starts() }

    /** Why it went away, or null when somebody chose to end it. */
    fun lost(isSuspended: Boolean, isEnding: Boolean): String? {
        brokeOff = isSuspended
        return when {
            isSuspended -> "the link to it broke"
            isEnding || isEndedHere -> null
            else -> "it was ended on the device"
        }
    }
}

/** What a TV has loaded when a link that broke is back. [atMs] is in the TV's own time. */
internal data class OnTheTv(val itemId: String?, val atMs: Long, val isPlaying: Boolean)
