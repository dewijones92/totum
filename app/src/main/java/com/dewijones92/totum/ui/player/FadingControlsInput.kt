package com.dewijones92.totum.ui.player

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import com.dewijones92.totum.common.Diag

internal sealed interface ControlsInput {
    data object Taken : ControlsInput

    data object ShowAndSwallow : ControlsInput
}

internal fun controlsInput(shownAtDown: Boolean): ControlsInput =
    if (shownAtDown) ControlsInput.Taken else ControlsInput.ShowAndSwallow

internal class SwallowedWhileHiding {
    var count = 0
        private set

    fun line(): String {
        count++
        return "dewidebug video controls: a touch went down while the controls were fading out, so they are shown " +
            "again at once and the rest of that touch is swallowed (not the seek bar, not a button, not a drag " +
            "over the picture) [swallowedSoFar=$count]"
    }
}

internal fun Modifier.noInputWhileHiding(
    shown: () -> Boolean,
    show: () -> Unit,
    swallowed: SwallowedWhileHiding,
): Modifier = pointerInput(swallowed) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        when (controlsInput(shownAtDown = shown())) {
            ControlsInput.Taken -> Unit
            ControlsInput.ShowAndSwallow -> {
                down.consume()
                Diag.log(CONTROLS_TAG, swallowed.line())
                show()
                swallowUntilUp(down)
            }
        }
    }
}

private suspend fun AwaitPointerEventScope.swallowUntilUp(down: PointerInputChange) {
    var change: PointerInputChange? = down
    while (change != null && change.pressed) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        event.changes.forEach { it.consume() }
        change = event.changes.firstOrNull { it.id == down.id }
    }
}

private const val CONTROLS_TAG = "player"
