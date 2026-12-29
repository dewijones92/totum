package com.dewijones92.totum.ui.player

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
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.ui.common.PadlockStage
import com.dewijones92.totum.ui.common.rememberTelling

/**
 * The gesture lock on the stage: the button that switches it on and the tip about it. The hold that switches it on, and
 * what lies over the picture while it is on, are [PadlockStage], which every page with a padlock shares.
 */

/**
 * The stage container wired with the gesture lock ([PadlockStage]), and the tip about its button. With no [lock] it
 * is a plain box.
 */
@Composable
internal fun GestureLockStage(
    lock: GestureLockControls?,
    hideControls: () -> Unit,
    isAnotherHold: (PointerId) -> Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    if (lock != null) GestureLockTip(lock)
    PadlockStage(
        lock = lock?.padlock,
        holdLocks = "a 3-second hold on the fullscreen picture",
        hideControls = hideControls,
        isAnotherHold = isAnotherHold,
        modifier = modifier,
        content = content,
    )
}

/** Once per device, on the first unlocked fullscreen video: points at the padlock button. */
@Composable
private fun GestureLockTip(lock: GestureLockControls) {
    val telling = rememberTelling()
    val tip = stringResource(R.string.gesture_lock_tip)
    LaunchedEffect(Unit) {
        if (!lock.locked && lock.takeTip()) telling.wentWell(tip, "gesturelock")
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
