@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.runtime.mutableStateOf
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
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.kids.Aim
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Goal
import com.dewijones92.totum.kids.KidsCorner
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val LocalCompany = compositionLocalOf { Company() }

internal data class Board(val wide: Float, val high: Float) {
    val side: Float get() = minOf(wide, high)

    fun spot(at: Dot): Offset = Offset(at.x * wide, at.y * high)

    fun dot(at: Offset): Dot = Dot((at.x / wide).coerceIn(0f, 1f), (at.y / high).coerceIn(0f, 1f))

    fun unit(at: Offset): Dot = Dot(at.x / side, at.y / side)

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

internal fun Modifier.standing(board: Board, side: Dp, wide: Dp = side, at: () -> Dot): Modifier = offset {
    val foot = board.spot(at())
    IntOffset((foot.x - wide.toPx() / 2).roundToInt(), (foot.y - side.toPx()).roundToInt())
}.size(wide, side)

internal class Landing(
    val goals: List<Goal>,
    private val reach: Float,
    private val holds: ((Dot) -> Int?)? = null,
    val fits: (Int) -> Boolean = { true },
    val takes: (Int, Dot) -> Boolean,
) {
    fun aim(board: Board, from: Offset, to: Offset, middle: Offset, othersFly: Boolean): Aim? {
        holds?.invoke(board.dot(to))?.let { return Aim(it, arrived = true).takeIf { !othersFly || fits(it.goal) } }
        val inUnits = goals.map { it.copy(at = board.unit(board.spot(it.at))) }
        return Aim.of(board.unit(from + middle), board.unit(to + middle), inUnits, reach)
            ?.takeIf { it.sure && !othersFly || fits(it.goal) }
    }
}

internal fun above(line: Float, goal: Dot, then: () -> Unit) = Landing(
    goals = listOf(Goal(goal)),
    reach = 0f,
    holds = { foot -> 0.takeIf { foot.y < line } },
) { _, _ ->
    then()
    true
}

@Composable
internal fun Carried(
    board: Board,
    at: Dot,
    side: Dp,
    spoken: String,
    tag: String,
    lands: Landing,
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    wide: Dp = side,
    content: @Composable BoxScope.() -> Unit,
) {
    val moved = remember { Animatable(Offset.Zero, Offset.VectorConverter) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val landing by rememberUpdatedState(lands)
    var flies by remember { mutableStateOf(false) }
    val lively = rememberLively()
    val practice = LocalPractice.current
    fun letGo() {
        if (flies) return
        val start = board.spot(at)
        val middle = with(density) { Offset(0f, -side.toPx() / 2) }
        val aim = landing.aim(board, from = start, to = start + moved.value, middle, practice.flying > 0)
        fun ends(there: Offset, meant: Aim?) {
            val taken = meant != null && landing.takes(meant.goal, board.dot(there))
            if (!taken && meant != null) practice.missed()
            scope.launch { if (taken) moved.snapTo(Offset.Zero) else moved.animateTo(Offset.Zero, ROLLS_BACK) }
        }
        if (aim == null || aim.arrived) return ends(start + moved.value, aim)
        val goal = landing.goals[aim.goal].at
        val fitted = landing.fits(aim.goal)
        flies = true
        Diag.log(KidsCorner.TAG, "a piece that was let go on its way goes on by itself")
        scope.launch {
            val there = board.spot(goal) - middle
            practice.flying++
            try {
                moved.animateTo(there - start, GOES_ON)
            } finally {
                flies = false
                practice.flying--
            }
            val still = landing.goals.getOrNull(aim.goal)?.at == goal && landing.fits(aim.goal) == fitted
            ends(there, aim.takeIf { still })
        }
    }
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = modifier
            .standing(board, side, wide) { at }
            .graphicsLayer {
                translationX = moved.value.x
                translationY = moved.value.y
            }
            .swelling(tag)
            .testTag(tag)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                if (flies) return@clickable
                lively.touch()
                onTap()
            }
            .pointerInput(board, at) {
                detectDragGestures(onDragEnd = ::letGo, onDragCancel = ::letGo) { change, by ->
                    change.consume()
                    if (!flies) scope.launch { moved.snapTo(moved.value + by) }
                }
            }
            .sparkling(lively),
        content = content,
    )
}

private val GOES_ON = tween<Offset>(GOES_ON_MS, easing = FastOutSlowInEasing)
private const val GOES_ON_MS = 380
private val ROLLS_BACK = spring<Offset>(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow)
