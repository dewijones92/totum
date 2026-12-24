package com.dewijones92.totum.ui.player

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.common.swallowRestOfGesture
import kotlinx.coroutines.delay

/**
 * The gesture lock on the stage: the button and the hold that switch it on, the sheet
 * that makes a locked screen take no touches, the corner hold that is its only way off,
 * and the badge that says it is on and how to get out. The state itself lives in
 * [GestureLock]; this file is only how the lock looks and listens on the fullscreen
 * picture. Split out of VideoStage.kt, which outgrew detekt's function limit as the lock grew.
 */

/**
 * The stage container wired with the gesture lock: hides the controls and ignores back
 * while locked, watches fullscreen holds to lock, and draws the badge and touch-swallowing
 * unlock sheet over [content] while locked. With no [lock] it is a plain box.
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
        if (lock != null && locked) LockedSheet(lock)
    }
}

/** What a locked stage draws over the picture: the badge, and the sheet that takes every touch. */
@Composable
private fun BoxScope.LockedSheet(lock: GestureLockControls) {
    var touches by remember { mutableIntStateOf(0) }
    var hinting by remember { mutableStateOf(true) }
    // As the lock lands, and again at any touch: whoever is holding a screen that does not
    // answer is told the way out, and it goes away again so it does not sit on the picture.
    LaunchedEffect(touches) {
        hinting = true
        delay(GESTURE_LOCK_HINT_MS)
        hinting = false
    }
    GestureLockBadge(hinting, Modifier.align(Alignment.TopCenter).padding(top = GESTURE_LOCK_BADGE_TOP_PADDING))
    val context = LocalContext.current
    GestureLockOverlay(
        onTouched = { touches++ },
        onUnlock = {
            lock.toggle("a 3-second hold on the top-left corner")
            Toast.makeText(context, R.string.gesture_lock_off, Toast.LENGTH_LONG).show()
        },
        modifier = Modifier.matchParentSize(),
    )
}

/**
 * What locking does to the stage besides the sheet: the controls go away as the lock
 * lands (they are not left showing under it), and back is ignored while it is on —
 * leaving fullscreen is an interaction too, and the corner hold is the only way out.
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
 * fullscreen. One tap on the padlock locks. Nothing asks first, because the badge says at once how to unlock.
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

/**
 * The pill that says the screen is locked, and while [hinting] how to unlock it. It stays up
 * the whole time the lock is on — not just at the toggle — because the lock outlives the video,
 * the fullscreen session and the app itself, so whoever picks the tablet up next can see the
 * screen is locked instead of fighting it. While locked it is also the only thing at the top of
 * the picture: the controls, title included, cannot be summoned, so it covers nothing.
 */
@Composable
private fun GestureLockBadge(hinting: Boolean, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(if (hinting) R.string.gesture_lock_hint else R.string.gesture_lock_badge),
        color = Color.White,
        style = MaterialTheme.typography.labelLarge,
        textAlign = TextAlign.Center,
        modifier = modifier
            .background(
                Color.Black.copy(alpha = GESTURE_LOCK_BADGE_ALPHA),
                RoundedCornerShape(GESTURE_LOCK_BADGE_CORNER),
            )
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .testTag(GESTURE_LOCK_BADGE_TAG),
    )
}

internal const val GESTURE_LOCK_BUTTON_TAG = "gesture-lock-button"
internal const val GESTURE_LOCK_HINT_MS = 5_000L
private val GESTURE_LOCK_BADGE_CORNER = 16.dp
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
 * reach it and fire it. The one press it leaves alone is [isAnotherHold]: a control
 * with a longer hold of its own (the swipes switch, ADR 261), which this would cut short.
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
private fun GestureLockOverlay(onTouched: () -> Unit, onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    val label = stringResource(R.string.gesture_lock)
    val touchedNow by rememberUpdatedState(onTouched)
    Box(
        modifier = modifier
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    touchedNow()
                    swallowRestOfGesture(down)
                }
            },
    ) {
        GestureLockUnlockCorner(onTouched, onUnlock, Modifier.align(Alignment.TopStart))
    }
}

/**
 * The padlock's only way off, mirroring the kid lock's unlock corner: a press in the
 * top-left corner still down after [GESTURE_LOCK_HOLD_MS]. The corner is small and
 * unmarked on purpose — the badge says in words where it is — because a hold
 * anywhere on the picture could be made by the child the lock is set for.
 */
@Composable
private fun GestureLockUnlockCorner(onTouched: () -> Unit, onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    val touchedNow by rememberUpdatedState(onTouched)
    Box(
        modifier
            .size(UNLOCK_CORNER_SIZE)
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown().consume()
                    // The sheet never sees this touch, so the corner asks for the hint itself:
                    // a tap or a short hold here is someone who has nearly remembered how.
                    touchedNow()
                    val lifted = withTimeoutOrNull(GESTURE_LOCK_HOLD_MS) { waitForUpOrCancellation() != null }
                    if (lifted == null) onUnlock()
                }
            },
    )
}
