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

    /**
     * Whether it is to play on. A link that broke for a moment comes back to a TV that may have played all the while,
     * and that one is not to be stopped.
     */
    fun isBack(playsThere: Boolean): Boolean {
        val goesOn = brokeOff && playsThere
        starts()
        return goesOn
    }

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
