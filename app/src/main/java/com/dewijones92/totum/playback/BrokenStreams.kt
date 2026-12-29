package com.dewijones92.totum.playback

import kotlinx.coroutines.flow.Flow

/**
 * The player's failures with its memory of jumps. The place of an item is taken when it fails and the waits come after
 * that, so what a person jumps to until it is recovered counts (ADR 331).
 */
internal class BrokenStreams(private val failures: Flow<StreamFailure>, private val jumps: JumpsDuringRestarts) {
    suspend fun recoverEach(recover: suspend (StreamFailure) -> Unit) = failures.collect { failure ->
        jumps.during(failure.itemId, "recovery of its stream") { recover(failure) }
    }

    /** Where it will start: at the place where it failed, or where a person has jumped to since. */
    fun startOf(failure: StreamFailure): Long = jumps.of(failure.itemId)?.toMs ?: failure.positionMs
}
