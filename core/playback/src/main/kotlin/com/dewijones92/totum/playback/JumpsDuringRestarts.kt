package com.dewijones92.totum.playback

import com.dewijones92.totum.domain.MediaItemId

/**
 * A restart takes the place of an item first and starts it later, seconds later when a stream is looked up again. What
 * a person jumps to in between is kept here, and the start goes there and not to the place that was taken (ADR 331).
 */
public class JumpsDuringRestarts {
    private class Restart {
        var running = 0
        var by = "start"
        var jumpedToMs: Long? = null
    }

    public data class Jump(val toMs: Long, val during: String)

    private val restarts = mutableMapOf<MediaItemId, Restart>()

    /** The place of [id] is taken now. A jump on it counts until each that [began] has [ended]. */
    @Synchronized
    public fun began(id: MediaItemId, by: String? = null) {
        val restart = restarts.getOrPut(id, ::Restart)
        restart.running++
        by?.let { restart.by = it }
    }

    @Synchronized
    public fun ended(id: MediaItemId) {
        val restart = restarts[id] ?: return
        if (--restart.running <= 0) restarts.remove(id)
    }

    /** Somebody asked for [id] itself, so what was jumped to before that is over. */
    @Synchronized
    public fun startedAfresh(id: MediaItemId) {
        restarts[id]?.jumpedToMs = null
    }

    @Synchronized
    public fun jumped(id: MediaItemId, toMs: Long) {
        restarts[id]?.jumpedToMs = toMs.coerceAtLeast(0)
    }

    /** [id] goes on at [placeMs] in another way or on another device, so an older restart of it goes there too. */
    @Synchronized
    public fun switchedAt(id: MediaItemId, placeMs: Long) {
        restarts[id]?.takeIf { placeMs > 0 && it.running > 1 }?.jumpedToMs = placeMs
    }

    @Synchronized
    public fun of(id: MediaItemId): Jump? = restarts[id]?.let { restart ->
        restart.jumpedToMs?.let { Jump(it, restart.by) }
    }

    /** The start of [id] ends its own turn after these [reads]. When they fail it never comes, so they end it. */
    public suspend fun <T> untilTheStart(id: MediaItemId, reads: suspend () -> T): T {
        var starts = false
        return try {
            reads().also { starts = true }
        } finally {
            if (!starts) ended(id)
        }
    }

    public suspend fun <T> during(id: MediaItemId, by: String, restart: suspend () -> T): T {
        began(id, by)
        return try {
            restart()
        } finally {
            ended(id)
        }
    }
}

/** A jump to 0 is a place like any other, unlike a start at 0, which means the saved place. */
internal fun startAfter(
    jump: JumpsDuringRestarts.Jump?,
    placeTakenMs: Long,
    isLive: Boolean,
    chosen: StartChoice,
): StartChoice = if (jump == null || isLive) {
    chosen
} else {
    StartChoice(jump.toMs, "jumped there during its ${jump.during}, which had taken the place ${placeTakenMs}ms")
}
