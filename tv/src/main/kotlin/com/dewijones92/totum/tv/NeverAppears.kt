package com.dewijones92.totum.tv

internal class NeverAppears {
    private var waitsSinceMs: Long? = null

    fun startAgain() {
        waitsSinceMs = null
    }

    fun isSo(atMs: Long, shown: Int, couldShow: Boolean): Boolean {
        if (shown > 0 || !couldShow) {
            startAgain()
            return false
        }
        val since = waitsSinceMs ?: atMs.also { waitsSinceMs = it }
        return atMs - since >= WAITS_MS
    }

    companion object {
        const val WAITS_MS = 8_000L
    }
}
