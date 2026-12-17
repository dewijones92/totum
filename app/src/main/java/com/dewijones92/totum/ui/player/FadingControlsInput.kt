package com.dewijones92.totum.ui.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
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
        var travel = 0f
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            event.changes.forEach { it.consume() }
            val change = event.changes.firstOrNull { it.id == down.id } ?: break
            travel = max(travel, (change.position - down.position).getDistance())
            if (!change.pressed) break
        }
        val outcome = controlsInput(shownAtTouch = false, travelPx = travel, slopPx = viewConfiguration.touchSlop)
        if (outcome is ControlsInput.Swallowed) {
            Diag.log(CONTROLS_TAG, swallowed.line(outcome, travel))
            if (outcome.showsTheControls) onTap()
        }
    }
}

private const val CONTROLS_TAG = "player"
