package com.dewijones92.totum.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@Stable
internal class HoldState(private val scope: CoroutineScope) {
    private var fill by mutableStateOf(Animatable(0f))
    private var filling: Job? = null
    private var finger by mutableStateOf<PointerId?>(null)

    var counting by mutableStateOf(false)
        private set

    val fraction: Float get() = fill.value

    val touched: Boolean get() = finger != null

    fun isHeldBy(id: PointerId): Boolean = finger == id

    fun begin(id: PointerId, holdMs: Int) {
        finger = id
        counting = true
        val fresh = Animatable(0f)
        fill = fresh
        filling = scope.launch(RealTime) { fresh.animateTo(1f, tween(holdMs, easing = LinearEasing)) }
    }

    fun settle(full: Boolean) {
        filling?.cancel()
        fill = Animatable(if (full) 1f else 0f)
        counting = false
    }

    fun lifted() {
        if (counting) settle(full = false)
        finger = null
    }
}

private object RealTime : MotionDurationScale {
    override val scaleFactor: Float = 1f
}

@Composable
internal fun rememberHoldState(): HoldState {
    val scope = rememberCoroutineScope()
    return remember(scope) { HoldState(scope) }
}

internal fun Modifier.holdToConfirm(
    hold: HoldState,
    holdMs: Int,
    label: String,
    onHeld: () -> Unit,
    onLetGoEarly: () -> Unit,
): Modifier = this
    .semantics {
        onLongClick(label = label) {
            onHeld()
            true
        }
    }
    .pointerInput(hold, holdMs) {
        awaitEachGesture {
            val down = awaitFirstDown()
            try {
                hold.begin(down.id, holdMs)
                val letGo = withTimeoutOrNull(holdMs.toLong()) {
                    waitForLetGo(down)
                    true
                } ?: false
                if (letGo) onLetGoEarly() else onHeld()
                hold.settle(full = !letGo)
                currentEvent.changes.firstOrNull { it.id == down.id && it.pressed }?.let { swallowRestOfGesture(it) }
            } finally {
                hold.lifted()
            }
        }
    }

private suspend fun AwaitPointerEventScope.waitForLetGo(down: PointerInputChange) {
    var change: PointerInputChange? = down
    while (change != null && change.pressed && !change.isOutOfBounds(size, extendedTouchPadding)) {
        change.consume()
        change = awaitPointerEvent().changes.firstOrNull { it.id == down.id }
    }
    change?.consume()
}

/** With [lateFingersToo] false, a finger that comes down after this is called is left to whatever is under it. */
internal suspend fun AwaitPointerEventScope.swallowRestOfGesture(
    down: PointerInputChange,
    pass: PointerEventPass = PointerEventPass.Main,
    lateFingersToo: Boolean = true,
) {
    val downNow = currentEvent.changes.filter { it.pressed }.map { it.id }.toSet() + down.id
    var change: PointerInputChange? = down
    while (change != null && change.pressed) {
        val event = awaitPointerEvent(pass)
        event.changes.filter { lateFingersToo || it.id in downNow }.forEach { it.consume() }
        change = event.changes.firstOrNull { it.id == down.id }
    }
}
