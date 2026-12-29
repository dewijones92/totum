package com.dewijones92.totum.playback

import com.dewijones92.totum.playback.cast.RisingCount
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The device that went away by itself last, as the session tells of it, and what waits here since (ADR 336). */
internal class GoneDevices(now: () -> Long) {
    private val known = MutableStateFlow<WentAway?>(null)
    val last: StateFlow<WentAway?> = known.asStateFlow()
    private val losses = RisingCount()
    val waits = WaitsHere(now)

    /**
     * The one whose place is to be saved, which is once for each loss. Whoever connects after a loss learns of it from
     * the first word, and that is no news: its place was saved, or it is older than what was played since.
     */
    fun told(gone: WentAway?, count: Int): WentAway? {
        val isNews = losses.rose(count)
        // First, so that whoever hears of the loss and presses Play at once finds the item waiting here.
        if (gone == null || isNews) waits.since(gone)
        known.value = gone
        return gone?.takeIf { isNews && !it.wasOver }
    }
}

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

    /** Whether [itemId] waits here though the player may still say that it plays. */
    fun holds(itemId: String?): Boolean =
        gone != null && gone?.itemId?.value == itemId && now() - sinceMs <= SETTLES_WITHIN_MS

    /** The person pressed Play here, so from now on it is what the player says. */
    fun isOver() {
        gone = null
    }

    companion object {
        const val SETTLES_WITHIN_MS = 2_000L
    }
}
