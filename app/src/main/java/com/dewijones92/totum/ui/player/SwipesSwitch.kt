package com.dewijones92.totum.ui.player

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwipeVertical
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.ui.common.HoldState
import com.dewijones92.totum.ui.common.holdToConfirm
import com.dewijones92.totum.ui.common.rememberHoldState
import kotlinx.coroutines.delay
import kotlin.math.ceil

@Stable
internal class SwipesSwitch(val hold: HoldState) {
    class Said(@param:StringRes val words: Int)

    var said by mutableStateOf<Said?>(null)
        private set

    fun say(@StringRes words: Int) {
        said = Said(words)
    }

    fun hush() {
        said = null
    }
}

@Composable
internal fun rememberSwipesSwitch(): SwipesSwitch {
    val hold = rememberHoldState()
    return remember(hold) { SwipesSwitch(hold) }
}

internal fun swipesHoldSecondsLeft(fraction: Float): Int =
    ceil((1f - fraction) * SWIPES_HOLD_MS / MS_PER_SECOND).toInt().coerceAtLeast(1)

@Composable
internal fun SwipesSwitchButton(lock: GestureLockControls, switch: SwipesSwitch) {
    val lockNow by rememberUpdatedState(lock)
    val color = LocalContentColor.current
    val off = lock.swipesOff
    val state = stringResource(if (off) R.string.swipes_switch_is_off else R.string.swipes_switch_is_on)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(SWIPES_BUTTON_SIZE)
            .testTag(SWIPES_SWITCH_BUTTON_TAG)
            .holdRing(switch.hold, color)
            .semantics(mergeDescendants = true) {
                contentDescription = state
                role = Role.Button
            }
            .holdToConfirm(
                hold = switch.hold,
                holdMs = SWIPES_HOLD_MS,
                label = stringResource(if (off) R.string.swipes_switch_turn_on else R.string.swipes_switch_turn_off),
                onHeld = {
                    val nowOff = !lockNow.swipesOff
                    lockNow.toggleSwipes("a hold on the swipes button in the fullscreen controls")
                    switch.say(if (nowOff) R.string.swipes_switch_now_off else R.string.swipes_switch_now_on)
                },
                onLetGoEarly = {
                    val stillOff = lockNow.swipesOff
                    val heldMs = (switch.hold.fraction * SWIPES_HOLD_MS).toInt()
                    Diag.log(
                        "gesturelock",
                        "dewidebug swipes button let go after about $heldMs of $SWIPES_HOLD_MS ms: the brightness " +
                            "and volume swipes stay ${if (stillOff) "off" else "on"}",
                    )
                    switch.say(if (stillOff) R.string.swipes_switch_hint_on else R.string.swipes_switch_hint_off)
                },
            ),
    ) {
        Icon(Icons.Filled.SwipeVertical, contentDescription = null, modifier = Modifier.struckThrough(off, color))
    }
}

@Composable
internal fun BoxScope.SwipesSwitchWords(lock: GestureLockControls?, switch: SwipesSwitch) {
    val said = switch.said
    LaunchedEffect(said) {
        if (said != null) {
            delay(SWIPES_SAID_MS)
            switch.hush()
        }
    }
    val secondsLeft by remember(switch) { derivedStateOf { swipesHoldSecondsLeft(switch.hold.fraction) } }
    val words = when {
        lock == null || lock.locked -> null
        switch.hold.counting -> stringResource(
            if (lock.swipesOff) R.string.swipes_switch_holding_on else R.string.swipes_switch_holding_off,
            secondsLeft,
        )
        else -> said?.let { stringResource(it.words) }
    }
    if (words != null) {
        Text(
            text = words,
            color = Color.White,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .align(WORDS_PLACE)
                .padding(horizontal = 24.dp)
                .background(Color.Black.copy(alpha = WORDS_BACKING_ALPHA), RoundedCornerShape(WORDS_CORNER))
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }
                .testTag(SWIPES_SWITCH_WORDS_TAG),
        )
    }
}

private fun Modifier.holdRing(hold: HoldState, color: Color): Modifier = drawBehind {
    if (hold.counting) {
        val width = RING_WIDTH.toPx()
        drawArc(
            color = color,
            startAngle = RING_TOP,
            sweepAngle = RING_WHOLE * hold.fraction,
            useCenter = false,
            topLeft = Offset(width / 2, width / 2),
            size = Size(size.width - width, size.height - width),
            style = Stroke(width),
        )
    }
}

private fun Modifier.struckThrough(struck: Boolean, color: Color): Modifier = drawWithContent {
    drawContent()
    if (struck) {
        val end = Offset(size.width, size.height)
        drawLine(Color.Black, Offset.Zero, end, strokeWidth = STRIKE_EDGE_WIDTH.toPx(), cap = StrokeCap.Round)
        drawLine(color, Offset.Zero, end, strokeWidth = STRIKE_WIDTH.toPx(), cap = StrokeCap.Round)
    }
}

internal const val SWIPES_HOLD_MS = 5_000
internal const val SWIPES_SAID_MS = 4_000L
internal const val SWIPES_SWITCH_BUTTON_TAG = "swipes-switch-button"
internal const val SWIPES_SWITCH_WORDS_TAG = "swipes-switch-words"
private const val MS_PER_SECOND = 1_000f
private const val WORDS_BACKING_ALPHA = 0.8f
private const val RING_TOP = -90f
private const val RING_WHOLE = 360f
private val WORDS_PLACE = BiasAlignment(horizontalBias = 0f, verticalBias = -0.5f)
private val WORDS_CORNER = 16.dp
private val SWIPES_BUTTON_SIZE = 48.dp
private val RING_WIDTH = 4.dp
private val STRIKE_WIDTH = 2.5.dp
private val STRIKE_EDGE_WIDTH = 6.dp
