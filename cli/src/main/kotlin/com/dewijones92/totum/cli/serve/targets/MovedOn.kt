package com.dewijones92.totum.cli.serve.targets

import kotlin.math.abs

internal class MovedOn {
    private var fromMs = 0L
    private var isThere = true

    fun loadedFrom(ms: Long) {
        fromMs = ms
        isThere = true
    }

    fun soughtTo(ms: Long) {
        fromMs = ms
        isThere = false
    }

    fun hasMovedAt(readMs: Long): Boolean {
        val away = abs(readMs - fromMs)
        if (away <= REACHED_SLACK_MS) isThere = true
        return isThere && away >= MOVED_MS
    }

    private companion object {
        const val REACHED_SLACK_MS = 5_000L
        const val MOVED_MS = 2_000L
    }
}
