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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Act
import com.dewijones92.totum.kids.Cue
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Movement
import com.dewijones92.totum.kids.mango.Happening
import com.dewijones92.totum.theme.KidsGold
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSun
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

internal class Way(val from: Dot, val to: Dot, val movement: Movement) {
    fun at(share: Float): Dot = when (movement) {
        Movement.TOUCH, Movement.LISTEN -> Dot(to.x, to.y + 0.1f * (1f - share))
        Movement.TURN -> {
            val angle = PI.toFloat() * (1f + 2f * share)
            val across = (to.x - from.x) / 2f
            Dot(from.x + across + across * cos(angle), from.y + across * 0.7f * sin(angle))
        }
        Movement.WIPE -> between(1f - abs(1f - 2f * share))
        Movement.DRAG, Movement.DRAW -> between(share)
    }

    private fun between(share: Float) = Dot(from.x + (to.x - from.x) * share, from.y + (to.y - from.y) * share)
}

@Composable
internal fun Helping(
    step: Any,
    board: Board,
    from: Dot,
    to: Dot,
    act: Act?,
    movement: Movement = act?.movement ?: Movement.TOUCH,
    glow: Dot = from,
    soon: Boolean = false,
    help: (() -> Unit)?,
) {
    val mango = LocalMango.current
    val company = LocalCompany.current
    val share = remember { Animatable(0f) }
    val way = Way(from, to, movement)
    DisposableEffect(mango, step, company.touches, company.here) {
        onDispose { mango?.feels(Happening.ShownEnough) }
    }
    val cue = rememberCue(step, act, Help(soon, help)) {
        share.snapTo(0f)
        mango?.shows(board.spot(to), high = (to.y - MANGO_AT) * 2f)
        share.animateTo(1f, tween(SHOWS_MS, easing = FastOutSlowInEasing))
        delay(STAYS_MS)
    }
    if (cue == Cue.NONE) return
    val clock = LocalClock.current
    val walks = cue == Cue.HAND && movement != Movement.TOUCH && movement != Movement.LISTEN
    Spacer(
        Modifier.fillMaxSize().testTag(KIDS_GLOW_TAG).drawBehind {
            if (act != Act.MAP) glowing(board.spot(glow), board.side * 0.13f, clock.floatValue)
            if (walks) footsteps(way, board, share.value)
        },
    )
    if (cue != Cue.HAND) return
    val side = HAND
    Drawn(
        "✋",
        side,
        Modifier.standing(board, side) { way.at(share.value).let { Dot(it.x, it.y + 0.08f) } }.testTag(KIDS_HAND_TAG),
    )
}

internal fun DrawScope.glowing(at: Offset, round: Float, seconds: Float) {
    val beat = 1f + 0.12f * sin(seconds * 4f)
    drawCircle(KidsSun, round * beat, at, alpha = 0.22f)
    drawCircle(KidsSun, round * beat, at, alpha = 0.9f, style = Stroke(round * 0.12f))
}

private fun DrawScope.footsteps(way: Way, board: Board, share: Float) {
    val dot = board.side * 0.012f
    repeat(STEPS) { nth ->
        val at = (nth + 0.5f) / STEPS
        drawCircle(KidsLight, dot * 1.5f, board.spot(way.at(at)))
        drawCircle(KidsGold, dot, board.spot(way.at(at)), alpha = if (at <= share) 1f else 0.45f)
    }
    if (way.movement != Movement.DRAG) return
    drawCircle(KidsLight, board.side * 0.09f, board.spot(way.to), alpha = 0.9f, style = Stroke(dot))
    drawCircle(KidsGold, board.side * 0.075f, board.spot(way.to), alpha = 0.9f, style = Stroke(dot))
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
internal const val KIDS_HAND_TAG = "kids-hand"
internal const val KIDS_SHOW_AGAIN_TAG = "kids-show-again"
internal val HAND = 84.dp
internal const val SHOWS_MS = 1_600
internal const val STAYS_MS = 700L
private const val MANGO_AT = 0.8f
private const val STEPS = 9
