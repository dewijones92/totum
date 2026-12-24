package com.dewijones92.totum.ui.player

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag

/**
 * The gesture lock on the stage: the hold that switches it on, the sheet that makes
 * a locked screen take no touches, the corner hold that is its only way off, and
 * the badge that says it is on. The state itself lives in [GestureLock]; this file
 * is only how the lock looks and listens on the fullscreen picture. Split out of
 * VideoStage.kt, which outgrew detekt's function limit as the lock grew.
 */

/**
 * The stage container wired with the gesture lock: hides the controls and ignores back
 * while locked, watches fullscreen holds to lock, and draws the badge and touch-swallowing
 * unlock sheet over [content] while locked.
 */
@Composable
internal fun GestureLockStage(
    fullscreen: Boolean,
    gestureLocked: Boolean,
    onToggleGestureLock: () -> Unit,
    hideControls: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    GestureLockEffects(fullscreen, gestureLocked, hideControls)
    // A 3-second hold on the fullscreen picture locks the screen (see GestureLock):
    // a toast says it happened, because the hold itself is invisible — and while
    // locked, the badge below stays on screen so the state is never a guess.
    val toggleGestureLock = gestureLockToggle(gestureLocked, onToggleGestureLock)
    Box(
        modifier = modifier.holdToLock(
            enabled = fullscreen,
            gestureLocked = gestureLocked,
            onHold = toggleGestureLock,
        ),
        contentAlignment = Alignment.Center,
    ) {
        content()
        if (fullscreen && gestureLocked) {
            GestureLockBadge(Modifier.align(Alignment.TopCenter).padding(top = GESTURE_LOCK_BADGE_TOP_PADDING))
            GestureLockOverlay(onUnlock = toggleGestureLock, modifier = Modifier.matchParentSize())
        }
    }
}

/**
 * What locking does to the stage besides the sheet: the controls go away as the lock
 * lands (they are not left showing under it), and back is ignored while it is on —
 * leaving fullscreen is an interaction too, and the corner hold is the only way out.
 * Lifted out of [VideoStageWithControls] like the helpers below (detekt's size limits).
 */
@Composable
internal fun GestureLockEffects(fullscreen: Boolean, gestureLocked: Boolean, hideControls: () -> Unit) {
    LaunchedEffect(gestureLocked) {
        if (gestureLocked) hideControls()
    }
    if (fullscreen && gestureLocked) {
        BackHandler { Diag.log("gesturelock", "back pressed while the screen is locked; ignored") }
    }
}

/**
 * The gesture lock's hold action: flips the lock and toasts the state it lands
 * in. [gestureLocked] is the state before the flip, so a locked stage toasts "off" —
 * the hold itself is invisible, and the toast is the only confirmation it happened.
 */
@Composable
internal fun gestureLockToggle(gestureLocked: Boolean, onToggleGestureLock: () -> Unit): () -> Unit {
    val context = LocalContext.current
    return {
        onToggleGestureLock()
        Toast.makeText(
            context,
            if (gestureLocked) R.string.gesture_lock_off else R.string.gesture_lock_on,
            Toast.LENGTH_LONG,
        ).show()
    }
}

/**
 * The pill that says the screen is locked. It stays up the whole time the lock is on —
 * not just at the toggle — because the lock outlives the video, the fullscreen session
 * and the app itself, so whoever picks the tablet up next can see the screen is locked
 * instead of fighting it. While locked it is also the only thing at the top of the
 * picture: the controls, title included, cannot be summoned, so it covers nothing.
 */
@Composable
internal fun GestureLockBadge(modifier: Modifier = Modifier) {
    Text(
        text = stringResource(R.string.gesture_lock_badge),
        color = Color.White,
        style = MaterialTheme.typography.labelLarge,
        modifier = modifier
            .background(Color.Black.copy(alpha = GESTURE_LOCK_BADGE_ALPHA), RoundedCornerShape(percent = 50))
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .testTag(GESTURE_LOCK_BADGE_TAG),
    )
}

internal const val GESTURE_LOCK_BADGE_TAG = "gesture-lock-badge"
private const val GESTURE_LOCK_BADGE_ALPHA = 0.6f
private const val GESTURE_LOCK_HOLD_MS = 3_000L
private val GESTURE_LOCK_BADGE_TOP_PADDING = 12.dp
private val UNLOCK_CORNER_SIZE = 72.dp

/**
 * The padlock's way on: a press on the picture that is still down, and has not
 * drifted past the touch slop, after [GESTURE_LOCK_HOLD_MS]. Observed in the Initial
 * pass, so a press that lifts or wanders sooner is just a press, and a plain
 * long-press does nothing. The wait mirrors the kid lock's unlock corner
 * (KidLockedStage): still down when the timeout runs out means the hold landed.
 *
 * Attached for the whole fullscreen session rather than only while unlocked, with
 * the lock state and the callback read through [rememberUpdatedState]: detaching
 * the moment the lock landed would hand the half-finished press back to whatever
 * is under the finger. So a press that begins while already locked is simply
 * ignored here — the sheet ([GestureLockOverlay]) owns the screen then, corner
 * aside — and when a hold does land, the rest of that press is consumed in the
 * Initial pass until the finger lifts. The finger may be resting on a visible
 * control (the play/pause centre, the fullscreen exit), which took the down
 * before the lock landed and is still on screen fading out; the lift must not
 * reach it and fire it.
 */
@Composable
internal fun Modifier.holdToLock(enabled: Boolean, gestureLocked: Boolean, onHold: () -> Unit): Modifier {
    val lockedNow by rememberUpdatedState(gestureLocked)
    val holdNow by rememberUpdatedState(onHold)
    return if (!enabled) {
        this
    } else {
        pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                if (!lockedNow) {
                    val drifted = withTimeoutOrNull(GESTURE_LOCK_HOLD_MS) { watchHold(down) }
                    if (drifted == null) {
                        holdNow()
                        swallowRestOfGesture(down, PointerEventPass.Initial)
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

/**
 * The locked stage's skin: a sheet over the whole picture that takes every touch and
 * does nothing with it, so nothing under it — the controls, the seek bar, the
 * brightness and volume drags — can be reached while the lock is on. The one hole is
 * the top-left corner, where a 3-second hold switches the lock off.
 */
@Composable
internal fun GestureLockOverlay(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.gesture_lock)
    Box(
        modifier = modifier
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    swallowRestOfGesture(down)
                }
            },
    ) {
        GestureLockUnlockCorner(onUnlock, Modifier.align(Alignment.TopStart))
    }
}

private suspend fun AwaitPointerEventScope.swallowRestOfGesture(
    down: PointerInputChange,
    pass: PointerEventPass = PointerEventPass.Main,
) {
    var change: PointerInputChange? = down
    while (change != null && change.pressed) {
        val event = awaitPointerEvent(pass)
        event.changes.forEach { it.consume() }
        change = event.changes.firstOrNull { it.id == down.id }
    }
}

/**
 * The padlock's only way off, mirroring the kid lock's unlock corner: a press in the
 * top-left corner still down after [GESTURE_LOCK_HOLD_MS]. The corner is small and
 * unmarked on purpose — the toast at lock time says where it is — because a hold
 * anywhere on the picture could be made by the child the lock is set for.
 */
@Composable
private fun GestureLockUnlockCorner(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(UNLOCK_CORNER_SIZE)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    val lifted = withTimeoutOrNull(GESTURE_LOCK_HOLD_MS) { waitForUpOrCancellation() != null }
                    if (lifted == null) onUnlock()
                }
            },
    )
}
