package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import com.dewijones92.totum.ui.common.rememberAnimatorScale

@Composable
internal fun rememberSceneClock(watched: Boolean): FloatState {
    val seconds = remember { mutableFloatStateOf(STARTS_AT) }
    val moves = rememberAnimatorScale() > 0f && watched
    LaunchedEffect(moves) {
        if (!moves) return@LaunchedEffect
        var last = withInfiniteAnimationFrameNanos { it }
        while (true) {
            withInfiniteAnimationFrameNanos { now ->
                if (now - last < A_PICTURE_NANOS) return@withInfiniteAnimationFrameNanos
                seconds.floatValue += minOf(now - last, LONGEST_STEP_NANOS) / NANOS
                last = now
            }
        }
    }
    return seconds
}

internal const val STARTS_AT = 4f
private const val NANOS = 1_000_000_000f
private const val A_PICTURE_NANOS = 30_000_000L
private const val LONGEST_STEP_NANOS = 100_000_000L
