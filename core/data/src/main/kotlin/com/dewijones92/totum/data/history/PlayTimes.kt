package com.dewijones92.totum.data.history

import com.dewijones92.totum.common.Diag

public object PlayTimes {

    public fun stamp(itemId: String, existingMs: Long?, requestedMs: Long?, nowMs: Long): Long? {
        if (requestedMs == null) return nowMs
        val at = minOf(requestedMs, nowMs)
        val clamped = if (requestedMs > nowMs) ", ${requestedMs - nowMs}ms ahead of now so clamped to now" else ""
        if (existingMs != null && existingMs >= at) {
            Diag.log(
                "history",
                "dewidebug history: $itemId played at $requestedMs$clamped is not newer than its entry at " +
                    "$existingMs; kept that entry and its device, nothing recorded",
            )
            return null
        }
        Diag.log(
            "history",
            "dewidebug history: $itemId recorded at $at$clamped (requested $requestedMs, now $nowMs, " +
                "${existingMs?.let { "replacing an older entry at $it" } ?: "no entry before"})",
        )
        return at
    }
}
