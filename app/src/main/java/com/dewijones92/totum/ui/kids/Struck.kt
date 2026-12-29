@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsStarDim
import kotlin.math.sin

@Composable
internal fun Struck(
    spoken: String,
    tag: String,
    onStrike: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.(Lively) -> Unit,
) {
    val lively = rememberLively()
    val strike by rememberUpdatedState(
        {
            lively.touch()
            onStrike()
        },
    )
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier.swelling(tag).testTag(tag).spokenButton(spoken) { strike() }.pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                strike()
            }
        },
    ) { content(lively) }
}

internal fun Modifier.spokenButton(spoken: String, onTouch: () -> Unit): Modifier = semantics {
    contentDescription = spoken
    role = Role.Button
    onClick {
        onTouch()
        true
    }
}

@Composable
internal fun BoxScope.Followed(
    board: Board,
    tag: String,
    spoken: String,
    onTouch: () -> Unit,
    onFinger: (from: Offset, to: Offset) -> Unit,
) {
    val touch by rememberUpdatedState(onTouch)
    val finger by rememberUpdatedState(onFinger)
    Box(
        Modifier.matchParentSize().testTag(tag).spokenButton(spoken) { touch() }.pointerInput(board) {
            awaitEachGesture {
                val down = awaitFirstDown()
                var last = down.position
                finger(last, last)
                drag(down.id) { change ->
                    val from = last
                    val by = change.position - from
                    for (nth in 1..BETWEEN) {
                        val to = if (nth == BETWEEN) change.position else from + by * (nth / BETWEEN.toFloat())
                        finger(last, to)
                        last = to
                    }
                }
            }
        },
    )
}

@Composable
internal fun Beads(board: Board, colours: List<Color?>, filled: Int, look: Look, down: Float = 0.11f) = Spacer(
    Modifier.fillMaxSize().drawBehind {
        val step = minOf(board.side * 0.15f, board.wide * 0.94f / colours.size)
        colours.forEachIndexed { nth, colour ->
            val across = board.wide / 2 + (nth - (colours.size - 1) / 2f) * step
            val at = Offset(across, board.high * down)
            val beat = if (nth == filled) 1f + 0.12f * sin(look.clock.floatValue * 4f) else 1f
            val round = step * 0.36f * beat
            drawCircle(KidsShade, round * 1.16f, at + Offset(0f, step * 0.05f), alpha = 0.18f)
            drawCircle(KidsLight, round * 1.16f, at)
            val full = nth < filled
            drawCircle(colour ?: KidsStarDim, round, at, alpha = if (full) 1f else 0.4f)
            if (full) drawCircle(KidsLight, round * 0.24f, at - Offset(round * 0.35f, round * 0.35f), alpha = 0.8f)
            if (nth == filled) drawCircle(colour ?: KidsStarDim, round, at, style = Stroke(step * 0.06f))
        }
    },
)

private const val BETWEEN = 5
