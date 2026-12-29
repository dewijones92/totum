@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Cue
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Movement
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSun
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
internal fun Helping(
    step: Any,
    board: Board,
    from: Dot,
    to: Dot,
    act: Act?,
    around: Ringed?,
    movement: Movement = act?.movement ?: Movement.TOUCH,
    soon: Boolean = false,
    onlyAsked: Boolean = false,
    ready: Boolean = true,
    help: (() -> Unit)?,
) {
    val mango = LocalMango.current
    val company = LocalCompany.current
    val share = remember { Animatable(0f) }
    val way = Way(from, to, movement)
    DisposableEffect(mango, step, company.touches, company.here) {
        onDispose { mango?.feels(Happening.ShownEnough) }
    }
    val cue = rememberCue(step, act, Help(soon, onlyAsked, ready, help)) {
        share.snapTo(0f)
        mango?.shows(board.spot(to), high = (to.y - MANGO_AT) * 2f)
        share.animateTo(1f, tween(SHOWS_MS, easing = FastOutSlowInEasing))
        delay(STAYS_MS)
    }
    if (cue == Cue.NONE) return
    if (around != null) {
        Swells(around.thing)
        RingAround(board, around)
    }
    if (cue != Cue.HAND) return
    if (movement != Movement.TOUCH && movement != Movement.LISTEN) {
        Spacer(Modifier.fillMaxSize().drawBehind { footsteps(way, board, share.value) })
    }
    if (movement == Movement.DRAG) GoesThere(board, to)
    val side = board.share(HAND).coerceIn(SMALLEST_HAND, LARGEST_HAND)
    Drawn(
        "✋",
        side,
        Modifier.standing(board, side) { way.at(share.value) }.testTag(KIDS_HAND_TAG).graphicsLayer {
            translationX = size.width * 0.14f
            translationY = minOf(size.height * 0.86f, (1f - way.at(share.value).y) * board.high)
        },
    )
}

internal class Ringed(
    val at: Dot,
    val wide: Dp,
    val high: Dp = wide,
    val stands: Boolean = true,
    val thing: String? = null,
    val round: Float = 0.5f,
)

@Composable
private fun RingAround(board: Board, around: Ringed) {
    val clock = LocalClock.current
    val room = min(around.wide, around.high) * ROOM
    Spacer(
        Modifier
            .offset {
                val at = board.spot(around.at)
                val middle = if (around.stands) at.y - around.high.toPx() / 2 else at.y
                IntOffset(
                    (at.x - (around.wide + room).toPx() / 2).roundToInt(),
                    (middle - (around.high + room).toPx() / 2).roundToInt(),
                )
            }
            .size(around.wide + room, around.high + room)
            .testTag(KIDS_GLOW_TAG)
            .drawBehind { ringing(clock.floatValue, around.round) },
    )
}

internal fun DrawScope.ringing(seconds: Float, round: Float) {
    val least = size.minDimension
    val thick = least * RING
    scale(1f + 0.05f * beat(seconds)) {
        fun line(colour: Color, share: Float, alpha: Float = 1f) = drawRoundRect(
            color = colour,
            topLeft = Offset(thick / 2, thick / 2),
            size = Size(size.width - thick, size.height - thick),
            cornerRadius = CornerRadius((least - thick) * round),
            alpha = alpha,
            style = Stroke(thick * share),
        )
        line(KidsInk, 1f, alpha = 0.55f)
        line(KidsLight, 0.82f)
        line(KidsSun, 0.5f)
    }
}

@Composable
private fun Swells(thing: String?) {
    val practice = LocalPractice.current
    DisposableEffect(practice, thing) {
        practice.pointsAt = thing
        onDispose { if (practice.pointsAt == thing) practice.pointsAt = null }
    }
}

@Composable
internal fun Modifier.swelling(tag: String): Modifier {
    val practice = LocalPractice.current
    val clock = LocalClock.current
    return graphicsLayer {
        if (practice.pointsAt != tag) return@graphicsLayer
        scaleX = 1f + 0.07f * beat(clock.floatValue)
        scaleY = scaleX
    }
}

private fun beat(seconds: Float): Float = (1f - cos((seconds - STARTS_AT) * 4f)) / 2

private fun DrawScope.footsteps(way: Way, board: Board, share: Float) {
    val dot = board.side * 0.012f
    repeat(STEPS) { nth ->
        val at = (nth + 0.5f) / STEPS
        drawCircle(KidsLight, dot * 1.5f, board.spot(way.at(at)))
        drawCircle(KidsGold, dot, board.spot(way.at(at)), alpha = if (at <= share) 1f else 0.45f)
    }
}

@Composable
private fun GoesThere(board: Board, goal: Dot) {
    val side = board.share(GOAL)
    Spacer(
        Modifier.standing(board, side) { board.middleOf(goal, -GOAL) }.testTag(KIDS_GOAL_TAG).drawBehind {
            val thick = board.side * 0.012f
            drawCircle(KidsLight, size.width / 2, alpha = 0.9f, style = Stroke(thick))
            drawCircle(KidsGold, size.width / 2 - thick * 1.25f, alpha = 0.9f, style = Stroke(thick))
        },
    )
}

@Composable
internal fun ShowMeAgain(side: Dp, modifier: Modifier = Modifier, onTouch: () -> Unit) {
    val spoken = stringResource(R.string.kids_show_again)
    val clock = LocalClock.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(side)
            .testTag(KIDS_SHOW_AGAIN_TAG)
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) { onTouch() }
            .shadow(3.dp, CircleShape)
            .background(KidsLight, CircleShape),
    ) {
        Drawn("✋", side * 0.72f, Modifier.graphicsLayer { rotationZ = sin(clock.floatValue * 2.2f) * 9f })
    }
}

internal const val KIDS_GLOW_TAG = "kids-glow"
internal const val KIDS_HERO_TAG = "kids-hero"
internal const val KIDS_GOAL_TAG = "kids-goal"
internal const val KIDS_HAND_TAG = "kids-hand"
internal const val KIDS_SHOW_AGAIN_TAG = "kids-show-again"
internal const val SHOWS_MS = 1_600
internal const val STAYS_MS = 700L
private const val MANGO_AT = 0.8f
private const val HAND = 0.19f
private const val GOAL = 0.18f
private val SMALLEST_HAND = 64.dp
private val LARGEST_HAND = 140.dp
private const val ROOM = 0.26f
private const val RING = 0.06f
private const val STEPS = 9
