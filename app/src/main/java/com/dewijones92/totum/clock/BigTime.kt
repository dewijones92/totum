package com.dewijones92.totum.clock

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import kotlinx.coroutines.delay

@Composable
internal fun rememberNow(clock: ClockController, key: Any?, waitMs: (Reading) -> Long): State<Reading> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val wait by rememberUpdatedState(waitMs)
    return produceState(clock.now(), clock, key, lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                val now = clock.now()
                value = now
                delay(wait(now).coerceAtLeast(QUICKEST_MS))
            }
        }
    }
}

@Composable
internal fun rememberNowOf(
    clock: ClockController,
    big: BigOf,
    timer: ClockTimer?,
    stopwatch: Stopwatch,
): State<Reading> {
    val animations = rememberAnimatorScale() > 0f
    val key = when (big) {
        is BigOf.Timer -> timer
        BigOf.Stopwatch -> stopwatch.state
        is BigOf.Ready, BigOf.Clock -> big
    }
    return rememberNow(clock, key) { now ->
        when {
            timer?.running == true -> {
                val left = timer.leftMs(now)
                if (left == 0L) clock.tell(ClockEvent.Look, "the big view, at zero")
                untilNext(left, discStepMs(timer.fullMs, animations))
            }
            timer?.goesOnInMs(now) == 0L -> {
                clock.tell(ClockEvent.Look, "the big view, as a pause ends")
                TimerLengths.SECOND_MS
            }
            big == BigOf.Stopwatch && stopwatch.running -> TENTH_MS
            else -> TimerLengths.SECOND_MS - now.wallMs % TimerLengths.SECOND_MS
        }
    }
}

@Composable
internal fun rememberSecondsNow(clock: ClockController): State<Reading> =
    rememberNow(clock, clock) { TimerLengths.SECOND_MS - it.wallMs % TimerLengths.SECOND_MS }

@Composable
internal fun rememberEndSoundTrouble(): EndSoundTrouble? {
    val context = LocalContext.current
    var trouble by remember { mutableStateOf<EndSoundTrouble?>(null) }
    LifecycleResumeEffect(context) {
        trouble = endSoundTrouble(context)
        onPauseOrDispose { }
    }
    return trouble
}

internal fun untilNext(leftMs: Long, stepMs: Long): Long = (leftMs % stepMs).takeIf { it > 0 } ?: stepMs

private const val QUICKEST_MS = 16L
private const val TENTH_MS = 100L
