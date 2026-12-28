@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.CountRound
import com.dewijones92.totum.kids.FindRound
import com.dewijones92.totum.kids.ListenRound
import com.dewijones92.totum.kids.PairsRound
import com.dewijones92.totum.kids.Pick
import com.dewijones92.totum.kids.Reward
import com.dewijones92.totum.kids.Round
import com.dewijones92.totum.kids.RoundStreak
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsRight
import com.dewijones92.totum.theme.KidsRightBorder
import com.dewijones92.totum.theme.KidsStarDim
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsTryAgain
import com.dewijones92.totum.theme.KidsTryAgainBorder
import kotlin.math.PI
import kotlin.math.sin

internal enum class CardMark { NONE, RIGHT, TRY_AGAIN, DIMMED }

internal data class Hint(val spot: Int?, val hand: Boolean)

internal data class TapFeedback(
    val page: Int,
    val spot: Int,
    val pick: Pick,
    val token: Int,
    val wrongSpots: Set<Int> = emptySet(),
    val rightSpots: Set<Int> = emptySet(),
)

internal val LocalFeedback = compositionLocalOf<TapFeedback?> { null }
internal val NO_HINT = Hint(spot = null, hand = false)
internal val LocalHint = compositionLocalOf { NO_HINT }
internal val LocalRewards = compositionLocalOf<Set<Reward>> { emptySet() }

internal fun markOf(round: Round, spot: Int, feedback: TapFeedback?): CardMark = when (round) {
    is PairsRound -> pairsMark(round, spot)
    is CountRound -> if (spot in round.counted) CardMark.RIGHT else CardMark.NONE
    is ListenRound -> if (spot in round.heard) CardMark.RIGHT else CardMark.NONE
    is FindRound -> findMark(round, spot, feedback)
}

private fun pairsMark(round: PairsRound, spot: Int): CardMark = when {
    round.cards[spot].word.id in round.matched -> CardMark.RIGHT
    round.turned.size == 2 && spot in round.turned -> CardMark.TRY_AGAIN
    else -> CardMark.NONE
}

private fun findMark(round: FindRound, spot: Int, feedback: TapFeedback?): CardMark {
    if (feedback == null || feedback.page != round.page) return CardMark.NONE
    return when {
        spot in feedback.rightSpots -> CardMark.RIGHT
        feedback.pick == Pick.SOMETHING_ELSE && feedback.spot == spot -> CardMark.TRY_AGAIN
        spot in feedback.wrongSpots -> CardMark.DIMMED
        else -> CardMark.NONE
    }
}

@Composable
internal fun rememberWobble(trigger: Int): Float {
    val anim = remember { Animatable(1f) }
    LaunchedEffect(trigger) {
        if (trigger == 0) return@LaunchedEffect
        anim.snapTo(0f)
        anim.animateTo(1f, tween(WOBBLE_MS))
    }
    return anim.value
}

@Composable
internal fun BoxScope.CardIndicator(spot: Int, mark: CardMark, side: Dp) {
    if (mark == CardMark.NONE) return
    val scale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "the mark appears",
    )
    val badge = (side * 0.28f).coerceIn(22.dp, 46.dp)
    val isRight = mark == CardMark.RIGHT
    val fill = if (isRight) KidsRight else KidsTryAgain
    val rim = if (isRight) KidsRightBorder else KidsTryAgainBorder
    val tag = if (isRight) "$KIDS_MARK_RIGHT_TAG$spot" else "$KIDS_MARK_WRONG_TAG$spot"
    Box(
        modifier = Modifier
            .align(Alignment.TopStart)
            .offset(x = -badge * 0.14f, y = -badge * 0.14f)
            .size(badge)
            .testTag(tag)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
                alpha = if (mark == CardMark.DIMMED) 0.78f else 1f
            }
            .shadow(3.dp, CircleShape)
            .background(fill, CircleShape)
            .border(2.dp, KidsLight, CircleShape)
            .drawBehind {
                drawCircle(rim, radius = size.minDimension * 0.48f, style = Stroke(size.minDimension * 0.06f))
                if (isRight) drawTick(KidsLight) else drawCross(KidsLight)
            },
    )
}

@Composable
internal fun BoxScope.HintHalo(spot: Int, side: Dp, clock: FloatState) {
    val shape = RoundedCornerShape(side * 0.26f)
    Spacer(
        Modifier
            .matchParentSize()
            .testTag("$KIDS_HINT_TAG$spot")
            .graphicsLayer {
                val pulse = 1f + 0.045f * sin(clock.floatValue * 5f)
                scaleX = pulse
                scaleY = pulse
            }
            .border(side * 0.045f, KidsSun, shape)
            .padding(side * 0.015f)
            .border(side * 0.025f, KidsGold, shape),
    )
}

@Composable
internal fun StreakStars(streak: RoundStreak, clock: FloatState, modifier: Modifier = Modifier) {
    val shake = rememberWobble(if (streak.broken) streak.token else 0)
    val star = remember { starPath() }
    val shown = minOf(streak.current, RoundStreak.MOST_STARS)
    val brokenFlash = streak.broken && shake < 1f
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .testTag(KIDS_STREAK_TAG)
            .background(KIDS_PAPER, RoundedCornerShape(16.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .graphicsLayer {
                if (shake < 1f) {
                    translationX = sin(shake * 4f * PI.toFloat()) * (1f - shake) * 10f
                }
            },
    ) {
        repeat(RoundStreak.MOST_STARS) { nth ->
            StreakStar(
                nth = nth,
                lit = nth < shown,
                glowing = streak.glowing,
                brokenFlash = brokenFlash,
                star = star,
                clock = clock,
            )
        }
    }
}

@Composable
private fun StreakStar(
    nth: Int,
    lit: Boolean,
    glowing: Boolean,
    brokenFlash: Boolean,
    star: Path,
    clock: FloatState,
) {
    val shines = lit && glowing
    val pop by animateFloatAsState(
        targetValue = if (lit) 1f else 0.78f,
        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium),
        label = "a streak star lights up",
    )
    val tint = when {
        shines -> KidsSun
        lit -> KidsGold
        brokenFlash -> KidsTryAgain.copy(alpha = 0.5f)
        else -> KidsStarDim
    }
    Spacer(
        Modifier
            .size(STAR_SIDE)
            .testTag(if (lit) "$KIDS_STAR_LIT_TAG$nth" else "$KIDS_STAR_DIM_TAG$nth")
            .drawBehind {
                val base = size.minDimension * 0.44f * pop
                val radius = if (shines) {
                    val pulsed = base * (1f + 0.08f * sin(clock.floatValue * 5f + nth))
                    drawCircle(KidsSun, pulsed * 1.15f, alpha = 0.35f)
                    pulsed
                } else {
                    base
                }
                placed(star, center, radius, tint)
            },
    )
}

internal fun DrawScope.drawTick(colour: Color) {
    val stroke = size.minDimension * 0.14f
    val path = Path().apply {
        moveTo(size.width * 0.26f, size.height * 0.52f)
        lineTo(size.width * 0.44f, size.height * 0.7f)
        lineTo(size.width * 0.76f, size.height * 0.32f)
    }
    drawPath(path, colour, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

internal fun DrawScope.drawCross(colour: Color) {
    val stroke = size.minDimension * 0.13f
    val a = size.width * 0.32f
    val b = size.width * 0.68f
    drawLine(colour, Offset(a, a), Offset(b, b), strokeWidth = stroke, cap = StrokeCap.Round)
    drawLine(colour, Offset(b, a), Offset(a, b), strokeWidth = stroke, cap = StrokeCap.Round)
}

internal fun DrawScope.drawStarTrail(origin: Offset, reach: Float, unit: Float, seconds: Float, star: Path) =
    repeat(TRAIL_STARS) { nth ->
        val progress = (seconds * 0.6f + nth / TRAIL_STARS.toFloat()) % 1f
        val x = origin.x + reach * progress
        val y = origin.y - unit * (0.28f + 0.22f * sin(progress * PI.toFloat() + nth))
        val radius = unit * (0.11f + 0.04f * (nth % 2)) * (1f - progress * 0.65f)
        val colour = if (nth % 2 == 0) KidsSun else KidsGold
        placed(star, Offset(x, y), radius, colour, alpha = (1f - progress) * 0.95f)
    }

internal const val KIDS_MARK_RIGHT_TAG = "kids-mark-right-"
internal const val KIDS_MARK_WRONG_TAG = "kids-mark-wrong-"
internal const val KIDS_HINT_TAG = "kids-hint-"
internal const val KIDS_STREAK_TAG = "kids-streak"
internal const val KIDS_STAR_LIT_TAG = "kids-star-lit-"
internal const val KIDS_STAR_DIM_TAG = "kids-star-dim-"
private val STAR_SIDE = 20.dp
private const val WOBBLE_MS = 460
private const val TRAIL_STARS = 6
