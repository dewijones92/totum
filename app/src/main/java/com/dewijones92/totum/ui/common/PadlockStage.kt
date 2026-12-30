package com.dewijones92.totum.ui.common

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag

/**
 * A page with a padlock: hides the controls and ignores back while locked, watches holds to lock, and lays [LockedStage]
 * over [content] while locked. With no [lock] it is a plain box, and with no [holdLocks] a hold does not lock. With
 * [wayOutStays] the unlock icon does not fade: something on the locked page waits for whoever may unlock it. [alsoHeld]
 * is the one other thing a hold does while the page stays locked.
 */
@Composable
internal fun PadlockStage(
    lock: PadlockControls?,
    holdLocks: String?,
    hideControls: () -> Unit,
    modifier: Modifier = Modifier,
    isAnotherHold: (PointerId) -> Boolean = { false },
    wayOutStays: Boolean = false,
    alsoHeld: AlsoHeld? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val locked = lock?.locked == true
    PadlockEffects(locked, lock?.tag.orEmpty(), hideControls)
    Box(
        modifier = modifier.holdToLock(
            enabled = lock != null && holdLocks != null,
            gestureLocked = locked,
            isAnotherHold = isAnotherHold,
            onHold = { lock?.toggle?.invoke(holdLocks.orEmpty()) },
        ),
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (lock != null && locked) LockedStage(lock, wayOutStays, alsoHeld)
    }
}

/**
 * What lies over a locked picture: the sheet that takes every touch, so nothing under it (the
 * controls, the seek bar, the brightness and volume drags) can be reached, and the icon that
 * unlocks. The icon shows as the lock lands, where the padlock was just tapped, and again at
 * any touch; at rest nothing is drawn (ADR 298).
 */
@Composable
private fun BoxScope.LockedStage(lock: PadlockControls, wayOutStays: Boolean, alsoHeld: AlsoHeld?) {
    val telling = rememberTelling()
    val off = stringResource(R.string.gesture_lock_off)
    val peek = rememberUnlockPeek(
        lock.tag,
        shows = "the unlock icon",
        staysMs = if (wayOutStays) Long.MAX_VALUE else UNLOCK_STAYS_MS,
    )
    LaunchedEffect(peek) { peek.show("the lock itself, as the locked picture appears") }
    LockedSheet(peek, name = stringResource(R.string.gesture_lock_sheet))
    UnlockIcon(peek, alsoHeld = alsoHeld) { why ->
        lock.toggle(why)
        telling.wentWell(off, lock.tag)
    }
}

/**
 * What locking does to the stage besides the sheet: the controls go away as the lock
 * lands (they are not left showing under it), and back is ignored while it is on —
 * leaving fullscreen is an interaction too, and the unlock icon is the only way out.
 */
@Composable
private fun PadlockEffects(locked: Boolean, tag: String, hideControls: () -> Unit) {
    LaunchedEffect(locked) {
        if (locked) hideControls()
    }
    if (locked) {
        BackHandler { Diag.log(tag, "back pressed while the screen is locked; ignored") }
    }
}

private const val LOCK_HOLD_MS = 3_000L

/**
 * The padlock's way on: a press on the picture that is still down, and has not
 * drifted past the touch slop, after [LOCK_HOLD_MS]. Observed in the Initial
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
                    val drifted = withTimeoutOrNull(LOCK_HOLD_MS) { watchHold(down) }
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
