package com.dewijones92.totum.data.targets

/** What the plays journal compares about a device: the one item it is at, never its whole queue. */
public data class TargetLook(
    val target: Target,
    val current: TargetEntry?,
    val playing: Boolean,
    val starting: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long? = null,
    val live: Boolean = false,
) {
    val settledPlaying: Boolean get() = playing && !starting
}

public fun TargetState.toLook(): TargetLook =
    TargetLook(target, current, playing, starting, positionMs, durationMs, isLive)
