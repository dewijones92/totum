package com.dewijones92.totum.ui.player

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.common.LockedSheet
import com.dewijones92.totum.ui.common.UnlockIcon
import com.dewijones92.totum.ui.common.rememberUnlockPeek
import com.dewijones92.totum.ui.common.swallowRestOfGesture

/**
 * The gesture lock on the stage: the button and the hold that switch it on, and what lies
 * over the picture while it is on. The way off is the icon every locked screen shares
 * ([UnlockIcon]). The state itself lives in [GestureLock]; this file is only how the lock
 * looks and listens on the fullscreen picture. Split out of VideoStage.kt, which outgrew
 * detekt's function limit as the lock grew.
 */

/**
 * The stage container wired with the gesture lock: hides the controls and ignores back
 * while locked, watches fullscreen holds to lock, and lays [LockedStage] over [content]
 * while locked. With no [lock] it is a plain box.
 */
@Composable
internal fun GestureLockStage(
    lock: GestureLockControls?,
    hideControls: () -> Unit,
    isAnotherHold: (PointerId) -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val locked = lock?.locked == true
    GestureLockEffects(locked, hideControls)
    if (lock != null) GestureLockTip(lock)
    Box(
        modifier = modifier.holdToLock(
            enabled = lock != null,
            gestureLocked = locked,
            isAnotherHold = isAnotherHold,
            onHold = { lock?.toggle?.invoke("a 3-second hold on the fullscreen picture") },
        ),
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (lock != null && locked) LockedStage(lock)
    }
}

/**
 * What lies over a locked picture: the sheet that takes every touch, so nothing under it (the
 * controls, the seek bar, the brightness and volume drags) can be reached, and the icon that
 * unlocks. The icon shows as the lock lands, where the padlock was just tapped, and again at
 * any touch; at rest nothing is drawn (ADR 298).
 */
@Composable
private fun BoxScope.LockedStage(lock: GestureLockControls) {
    val context = LocalContext.current
    val peek = rememberUnlockPeek("gesturelock", shows = "the unlock icon")
    LaunchedEffect(peek) { peek.show("the lock itself, as the locked picture appears") }
    LockedSheet(peek, name = stringResource(R.string.gesture_lock_sheet))
    UnlockIcon(peek) { why ->
        lock.toggle(why)
        Toast.makeText(context, R.string.gesture_lock_off, Toast.LENGTH_LONG).show()
    }
}

/**
 * What locking does to the stage besides the sheet: the controls go away as the lock
 * lands (they are not left showing under it), and back is ignored while it is on —
 * leaving fullscreen is an interaction too, and the unlock icon is the only way out.
 */
@Composable
private fun GestureLockEffects(locked: Boolean, hideControls: () -> Unit) {
    LaunchedEffect(locked) {
        if (locked) hideControls()
    }
    if (locked) {
        BackHandler { Diag.log("gesturelock", "back pressed while the screen is locked; ignored") }
    }
}

/** Once per device, on the first unlocked fullscreen video: points at the padlock button. */
@Composable
private fun GestureLockTip(lock: GestureLockControls) {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        if (!lock.locked && lock.takeTip()) {
            Toast.makeText(context, R.string.gesture_lock_tip, Toast.LENGTH_LONG).show()
        }
    }
}

/**
 * The stage's bottom-right corner: the swipes switch and the padlock where there is a lock, then the way in or out of
 * fullscreen. One tap on the padlock locks. Nothing asks first, because the icon that unlocks comes up
 * in the same place at once, with how to use it.
 */
@Composable
internal fun StageCornerButtons(
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    lock: GestureLockControls?,
    swipes: SwipesSwitch,
    modifier: Modifier = Modifier,
) {
    Row(modifier) {
        if (lock != null) {
            SwipesSwitchButton(lock, swipes)
            IconButton(
                onClick = { lock.toggle("the padlock button in the fullscreen controls") },
                modifier = Modifier.testTag(GESTURE_LOCK_BUTTON_TAG),
            ) {
                Icon(Icons.Filled.Lock, contentDescription = stringResource(R.string.gesture_lock_button))
            }
        }
        IconButton(onClick = onToggleFullscreen) {
            val icon = if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen
            val desc = if (fullscreen) R.string.fullscreen_exit else R.string.fullscreen_enter
            Icon(icon, contentDescription = stringResource(desc))
        }
    }
}

internal const val GESTURE_LOCK_BUTTON_TAG = "gesture-lock-button"
private const val GESTURE_LOCK_HOLD_MS = 3_000L

/**
 * The padlock's way on: a press on the picture that is still down, and has not
 * drifted past the touch slop, after [GESTURE_LOCK_HOLD_MS]. Observed in the Initial
 * pass, so a press that lifts or wanders sooner is just a press, and a plain
 * long-press does nothing. Still down when the timeout runs out means the hold landed.
 *
 * Attached for the whole fullscreen session rather than only while unlocked, with
 * the lock state and the callback read through [rememberUpdatedState]: detaching
 * the moment the lock landed would hand the half-finished press back to whatever
 * is under the finger. So a press that begins while already locked is simply
 * ignored here, because the sheet ([LockedSheet]) owns the screen then, and when a
 * hold does land, the rest of that press is consumed in the
 * Initial pass until the finger lifts. The finger may be resting on a visible
 * control (the play/pause centre, the fullscreen exit), which took the down
 * before the lock landed and is still on screen fading out; the lift must not
 * reach it and fire it. A finger that comes down later is left alone: a hand that locked
 * the picture may go on resting there while someone unlocks with another finger. The one
 * press that never locks is [isAnotherHold]: a control with a longer hold of its own (the
 * swipes switch, ADR 261), which this would cut short.
 */
@Composable
private fun Modifier.holdToLock(
    enabled: Boolean,
    gestureLocked: Boolean,
    isAnotherHold: (PointerId) -> Boolean,
    onHold: () -> Unit,
): Modifier {
    val lockedNow by rememberUpdatedState(gestureLocked)
    val holdNow by rememberUpdatedState(onHold)
    val isAnotherHoldNow by rememberUpdatedState(isAnotherHold)
    return if (!enabled) {
        this
    } else {
        pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!lockedNow) {
                    val drifted = withTimeoutOrNull(GESTURE_LOCK_HOLD_MS) { watchHold(down) }
                    if (drifted == null && !isAnotherHoldNow(down.id)) {
                        holdNow()
                        swallowRestOfGesture(down, PointerEventPass.Initial, lateFingersToo = false)
                    }
                }
            }
        }
    }
}

/** True if the press lifted or drifted; the caller's timeout turns "still down" into null. */
private suspend fun AwaitPointerEventScope.watchHold(down: PointerInputChange): Boolean {
    var change: PointerInputChange? = down
    var drifted = false
    while (change != null && change.pressed && !drifted) {
        val event = awaitPointerEvent(PointerEventPass.Initial)
        change = event.changes.firstOrNull { it.id == down.id }
        drifted = change != null &&
            (change.position - down.position).getDistance() > viewConfiguration.touchSlop
    }
    return drifted
}
