package com.dewijones92.totum.playback

public class ResetSeekGuard(private val elapsedMs: () -> Long) {
    private class Reset(val itemId: String, val atMs: Long)

    private var last: Reset? = null

    public fun arm(itemId: String) {
        last = Reset(itemId, elapsedMs())
    }

    public fun clear() {
        last = null
    }

    public fun leavesOut(itemId: String, positionMs: Long, sought: Boolean): Boolean {
        val reset = last?.takeIf { it.itemId == itemId } ?: return false
        val sinceMs = elapsedMs() - reset.atMs
        val hasNotLeftTheStart = positionMs < WORTH_KEEPING_MS
        val isStillTheOldPlace =
            !sought && sinceMs < SETTLES_WITHIN_MS && positionMs > WORTH_KEEPING_MS + sinceMs * FASTEST
        if (hasNotLeftTheStart || isStillTheOldPlace) return true
        last = null
        return false
    }

    private companion object {
        const val WORTH_KEEPING_MS = 5_000L
        const val SETTLES_WITHIN_MS = 10_000L
        const val FASTEST = 4
    }
}
