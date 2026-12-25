package com.dewijones92.totum.targets

import com.dewijones92.totum.playback.MOVED_WHILE_PAUSED_MS
import com.dewijones92.totum.playback.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

class MovedWhilePaused(private val states: StateFlow<PlaybackState?>) {
    private class Pause(val itemId: String, val atMs: Long)

    private var played: String? = null

    @Volatile
    private var pause: Pause? = null

    fun follow(scope: CoroutineScope) {
        scope.launch { states.collect(::note) }
    }

    fun isMoved(itemId: String, nowAtMs: Long): Boolean =
        pause?.takeIf { it.itemId == itemId }?.let { abs(nowAtMs - it.atMs) > MOVED_WHILE_PAUSED_MS } == true

    private fun note(state: PlaybackState?) {
        val id = state?.itemId?.value
        when {
            state == null || state.wantsToPlay -> {
                played = id
                pause = null
            }
            played == id -> {
                played = null
                pause = Pause(state.itemId.value, state.positionMs)
            }
            pause?.itemId != id -> pause = null
        }
    }
}
