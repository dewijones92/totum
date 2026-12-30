package com.dewijones92.totum.clock

import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
public data class Reading(val boot: Int, val elapsedMs: Long, val wallMs: Long) {

    public val bootWallMs: Long get() = wallMs - elapsedMs

    public fun sameBoot(mark: Reading): Boolean = boot == mark.boot && elapsedMs >= mark.elapsedMs

    public fun since(mark: Reading): Long =
        (if (sameBoot(mark)) elapsedMs - mark.elapsedMs else wallMs - mark.wallMs).coerceAtLeast(0)

    public fun later(ms: Long): Reading = copy(elapsedMs = elapsedMs + ms, wallMs = wallMs + ms)

    public fun wallMovedSince(mark: Reading): Long {
        val moved = wallMs - mark.wallMs - (elapsedMs - mark.elapsedMs)
        return if (sameBoot(mark) && abs(moved) > WALL_NOISE_MS) moved else 0
    }
}

private const val WALL_NOISE_MS = 1_000L
