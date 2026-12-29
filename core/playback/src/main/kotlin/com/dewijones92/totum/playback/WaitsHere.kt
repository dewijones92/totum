package com.dewijones92.totum.playback

/**
 * The session tells of a device that went away, more than once, before the player tells that the item is paused here.
 * Whoever looks in between must not see it play: a rescue or a load for the phone would start it aloud (ADR 336).
 */
internal class WaitsHere(private val now: () -> Long) {
    private var gone: WentAway? = null
    private var sinceMs = 0L

    /** Null when a device plays again, so nothing waits. */
    fun since(gone: WentAway?) {
        this.gone = gone
        sinceMs = now()
    }

    /** What the player says, or that it waits while the player has not said so yet. */
    fun seen(state: PlaybackState?): PlaybackState? {
        val waits = gone ?: return state
        val stale = state?.takeIf { it.itemId == waits.itemId && it.wantsToPlay }
        if (stale == null || now() - sinceMs > SETTLES_WITHIN_MS) {
            gone = null
            return state
        }
        return stale.copy(isPlaying = false, wantsToPlay = false, positionMs = waits.atMs)
    }

    companion object {
        const val SETTLES_WITHIN_MS = 2_000L
    }
}
