package com.dewijones92.totum.ui.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import com.dewijones92.totum.common.Diag
import kotlin.math.max

enum class FadeTouch(val words: String) {
    TAP("a tap"),
    DRAG("a drag"),
}

sealed interface ControlsInput {
    data object Taken : ControlsInput

    data class Swallowed(val touch: FadeTouch) : ControlsInput {
        val showsTheControls: Boolean get() = touch == FadeTouch.TAP
    }
}

internal fun controlsInput(shownAtTouch: Boolean, travelPx: Float, slopPx: Float): ControlsInput = when {
    shownAtTouch -> ControlsInput.Taken
    travelPx <= slopPx -> ControlsInput.Swallowed(FadeTouch.TAP)
    else -> ControlsInput.Swallowed(FadeTouch.DRAG)
}

internal class SwallowedWhileHiding {
    var count = 0
        private set

    fun line(swallowed: ControlsInput.Swallowed, travelPx: Float): String {
        count++
        val then = if (swallowed.showsTheControls) {
            "the controls are shown again, as a tap on the video does"
        } else {
            "nothing happens"
        }
        return "dewidebug video controls: ${swallowed.touch.words} landed while the controls were fading out, " +
            "so no control took it (not the seek bar, not a button); $then [moved=${travelPx.toInt()}px " +
            "swallowedSoFar=$count]"
    }
}

internal fun Modifier.noInputWhileHiding(
    shown: () -> Boolean,
    onTap: () -> Unit,
    swallowed: SwallowedWhileHiding,
): Modifier = pointerInput(swallowed) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        if (shown()) return@awaitEachGesture
        down.consume()
        val travel = swallowUntilUp(down)
        val outcome = controlsInput(shownAtTouch = false, travelPx = travel, slopPx = viewConfiguration.touchSlop)
        if (outcome is ControlsInput.Swallowed) {
            Diag.log(CONTROLS_TAG, swallowed.line(outcome, travel))
            if (outcome.showsTheControls) onTap()
        }
    }
}

private suspend fun AwaitPointerEventScope.swallowUntilUp(down: PointerInputChange): Float {
    var travel = 0f
    var change: PointerInputChange? = down
    while (change != null && change.pressed) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        event.changes.forEach { it.consume() }
        change = event.changes.firstOrNull { it.id == down.id }
        change?.let { travel = max(travel, (it.position - down.position).getDistance()) }
    }
    return travel
}

private const val CONTROLS_TAG = "player"
