@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import com.dewijones92.totum.kids.Dot
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val LocalCompany = compositionLocalOf { Company() }

internal data class Board(val wide: Float, val high: Float) {
    val side: Float get() = minOf(wide, high)

    fun spot(at: Dot): Offset = Offset(at.x * wide, at.y * high)

    fun dot(at: Offset): Dot = Dot((at.x / wide).coerceIn(0f, 1f), (at.y / high).coerceIn(0f, 1f))

    fun middleOf(foot: Dot, share: Float): Dot = Dot(foot.x, foot.y - side * share / 2 / high)
}

@Composable
internal fun OnABoard(modifier: Modifier = Modifier, content: @Composable BoxScope.(Board) -> Unit) =
    LocalMango.current.let { mango ->
        BoxWithConstraints(modifier.fillMaxSize().onPlaced { mango?.boardAt = it.positionInRoot() }) {
            content(remember(constraints) { Board(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat()) })
        }
    }

@Composable
internal fun Board.share(of: Float): Dp = with(LocalDensity.current) { (side * of).toDp() }

internal fun Modifier.standing(board: Board, side: Dp, at: () -> Dot): Modifier = offset {
    val foot = board.spot(at())
    IntOffset((foot.x - side.toPx() / 2).roundToInt(), (foot.y - side.toPx()).roundToInt())
}.size(side)

@Composable
internal fun Carried(
    board: Board,
    at: Dot,
    side: Dp,
    spoken: String,
    tag: String,
    onDrop: (Dot) -> Boolean,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val moved = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val drop by rememberUpdatedState(onDrop)
    val lively = rememberLively()
    val practice = LocalPractice.current
    fun letGo() {
        val here = board.dot(board.spot(at) + moved.value)
        val taken = drop(here)
        if (!taken) practice.missed()
        scope.launch { if (taken) moved.snapTo(Offset.Zero) else moved.animateTo(Offset.Zero, ROLLS_BACK) }
    }
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier
            .standing(board, side) { at }
            .graphicsLayer {
                translationX = moved.value.x
                translationY = moved.value.y
            }
            .swelling(tag)
            .testTag(tag)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                lively.touch()
                onTap()
            }
            .pointerInput(board, at) {
                detectDragGestures(onDragEnd = ::letGo, onDragCancel = ::letGo) { change, by ->
                    change.consume()
                    scope.launch { moved.snapTo(moved.value + by) }
                }
            }
            .sparkling(lively),
        content = content,
    )
}

private val ROLLS_BACK = spring<Offset>(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)
