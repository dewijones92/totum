package com.dewijones92.totum.playback

public class ResetSeekGuard {
    private var pendingItemId: String? = null

    public fun arm(itemId: String) {
        pendingItemId = itemId
    }

    public fun clear() {
        pendingItemId = null
    }

    public fun consume(itemId: String?, positionMs: Long): Boolean {
        val pending = pendingItemId ?: return false
        pendingItemId = null
        return itemId == pending && positionMs <= LAND_TOLERANCE_MS
    }

    private companion object {
        const val LAND_TOLERANCE_MS = 1_000L
    }
}
