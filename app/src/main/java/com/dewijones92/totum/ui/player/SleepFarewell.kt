package com.dewijones92.totum.ui.player

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.SleepTimerFinished
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

class SleepFarewell(
    private val finished: Flow<SleepTimerFinished>,
    private val playback: StateFlow<PlaybackState?>,
    private val kidLocked: StateFlow<Boolean>,
    private val inForeground: () -> Boolean,
    private val scope: CoroutineScope,
    private val displayFor: Duration = DEFAULT_DISPLAY_FOR,
    private val onTimedOut: () -> Unit = {},
) {
    private val mutableState = MutableStateFlow<SleepFarewellState>(SleepFarewellState.Hidden)
    val state: StateFlow<SleepFarewellState> = mutableState.asStateFlow()

    private var timeoutJob: Job? = null
    private var watchJob: Job? = null
    private var initialItemId: MediaItemId? = null
    private var sawNotPlaying: Boolean = true

    fun start(): Job {
        watchJob?.cancel()
        val parent = scope.launch {
            launch { finished.collect(::onSleepTimerFinished) }
            launch { playback.collect(::onPlaybackChanged) }
            launch {
                kidLocked.collect { locked ->
                    if (locked && mutableState.value is SleepFarewellState.Showing) {
                        dismiss("kid lock turned on")
                    }
                }
            }
        }
        parent.invokeOnCompletion {
            timeoutJob?.cancel()
            timeoutJob = null
        }
        watchJob = parent
        return parent
    }

    fun dismiss(why: String) {
        timeoutJob?.cancel()
        timeoutJob = null
        val current = mutableState.value
        if (current !is SleepFarewellState.Showing) return
        Diag.log(TAG, "dewidebug sleep farewell dismissed: $why [reason=${current.reason}]")
        mutableState.value = SleepFarewellState.Hidden
    }

    private fun onSleepTimerFinished(event: SleepTimerFinished) {
        val foreground = inForeground()
        val locked = kidLocked.value
        if (!foreground) {
            Diag.log(
                TAG,
                "dewidebug sleep farewell skipped: app is not in the foreground " +
                    "[reason=${event.reason} kidLocked=$locked]",
            )
            return
        }
        if (locked) {
            Diag.log(
                TAG,
                "dewidebug sleep farewell skipped: kid lock is on [reason=${event.reason}]",
            )
            return
        }
        show(event.reason)
    }

    private fun show(reason: String) {
        timeoutJob?.cancel()
        val now = playback.value
        initialItemId = now?.itemId
        sawNotPlaying = now?.isPlaying != true
        Diag.log(
            TAG,
            "dewidebug sleep farewell shown for $displayFor " +
                "[reason=$reason playing=${now?.isPlaying} item=${now?.itemId?.value}]",
        )
        mutableState.value = SleepFarewellState.Showing(reason)
        timeoutJob = scope.launch {
            delay(displayFor)
            if (mutableState.value is SleepFarewellState.Showing) {
                Diag.log(
                    TAG,
                    "dewidebug sleep farewell ended after $displayFor: letting the screen turn off [reason=$reason]",
                )
                mutableState.value = SleepFarewellState.Hidden
                onTimedOut()
            }
        }
    }

    private fun onPlaybackChanged(state: PlaybackState?) {
        if (mutableState.value !is SleepFarewellState.Showing) return
        if (state?.isPlaying != true) {
            sawNotPlaying = true
            return
        }
        if (sawNotPlaying || state.itemId != initialItemId) {
            dismiss("playback started (${state.itemId.value})")
        }
    }

    companion object {
        private const val TAG = "sleep"
        val DEFAULT_DISPLAY_FOR: Duration = 4_500.milliseconds
    }
}

sealed interface SleepFarewellState {
    data object Hidden : SleepFarewellState
    data class Showing(val reason: String) : SleepFarewellState
}
