package com.dewijones92.totum.clock

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.dewijones92.totum.R
import com.dewijones92.totum.theme.ClockDial
import com.dewijones92.totum.theme.ClockDialDots
import com.dewijones92.totum.theme.ClockNearlyOver
import com.dewijones92.totum.theme.ClockPlenty
import com.dewijones92.totum.theme.ClockSun
import com.dewijones92.totum.theme.ClockUnderHalf
import com.dewijones92.totum.ui.common.rememberAnimatorScale
import kotlin.math.cos
import kotlin.math.sin

internal val DiscPhase.colour: Color
    get() = when (this) {
        DiscPhase.PLENTY -> ClockPlenty
        DiscPhase.UNDER_HALF -> ClockUnderHalf
        DiscPhase.NEARLY_OVER -> ClockNearlyOver
    }

@Composable
internal fun ShrinkingDisc(
    timer: ClockTimer,
    now: State<Reading>,
    modifier: Modifier = Modifier,
    paused: Boolean = false,
) {
    val still = rememberAnimatorScale() == 0f
    val phase by remember(timer, now) { derivedStateOf { discPhase(timer.fraction(now.value)) } }
    val colour by animateColorAsState(phase.colour, if (still) snap() else tween(PHASE_FADE_MS), label = "disc")
    val resources = LocalResources.current
    val words by remember(timer, now, resources) {
        derivedStateOf {
            val minutes = (timer.leftMs(now.value) + TimerLengths.MINUTE_MS - 1) / TimerLengths.MINUTE_MS
            resources.getQuantityString(R.plurals.clock_disc_minutes, minutes.toInt(), minutes.toInt())
        }
    }
    val stands = stringResource(R.string.clock_disc_paused, words)
    Canvas(modifier.semantics { contentDescription = if (paused) stands else words }) {
        dial()
        val left = timer.fraction(now.value)
        val across = size.minDimension * WEDGE_SHARE
        drawArc(
            color = colour,
            startAngle = TOP_DEGREES + FULL_TURN * (1 - left),
            sweepAngle = FULL_TURN * left,
            useCenter = true,
            topLeft = Offset((size.width - across) / 2, (size.height - across) / 2),
            size = Size(across, across),
            alpha = if (paused) PAUSED_ALPHA else 1f,
        )
        if (paused) pauseSign(colour) else drawCircle(ClockDial, radius = size.minDimension * HUB_SHARE)
    }
}

@Composable
internal fun SmilingSun(modifier: Modifier = Modifier) {
    val still = rememberAnimatorScale() == 0f
    val risen = remember { Animatable(if (still) 1f else RISES_FROM) }
    LaunchedEffect(still) { if (still) risen.snapTo(1f) else risen.animateTo(1f, tween(RISE_MS)) }
    val words = stringResource(R.string.clock_sun)
    Canvas(modifier.semantics { contentDescription = words }) {
        drawCircle(ClockDial)
        scale(risen.value) { sun() }
    }
}

private fun DrawScope.dial() {
    drawCircle(ClockDial)
    val far = size.minDimension * DOTS_AT
    repeat(DOTS) { i ->
        val turn = Math.PI * 2 * i / DOTS
        val share = if (i % DOTS_TO_A_BIG_ONE == 0) BIG_DOT_SHARE else DOT_SHARE
        drawCircle(
            ClockDialDots,
            radius = size.minDimension * share,
            center = center + Offset((sin(turn) * far).toFloat(), (-cos(turn) * far).toFloat()),
        )
    }
}

private fun DrawScope.pauseSign(colour: Color) {
    val whole = size.minDimension
    drawCircle(ClockDial, radius = whole * PAUSE_ROUND)
    drawCircle(colour, radius = whole * PAUSE_ROUND, style = Stroke(whole * PAUSE_EDGE))
    val bar = Size(whole * PAUSE_BAR_WIDE, whole * PAUSE_BAR_HIGH)
    listOf(-1, 1).forEach { side ->
        drawRoundRect(
            colour,
            topLeft = center + Offset(side * whole * PAUSE_BAR_ASIDE - bar.width / 2, -bar.height / 2),
            size = bar,
            cornerRadius = CornerRadius(bar.width / 3),
        )
    }
}

private fun DrawScope.sun() {
    val whole = size.minDimension
    repeat(DOTS) { i ->
        val turn = Math.PI * 2 * i / DOTS
        val way = Offset(sin(turn).toFloat(), -cos(turn).toFloat())
        drawLine(
            ClockSun,
            center + way * (whole * RAY_FROM),
            center + way * (whole * RAY_TO),
            strokeWidth = whole * RAY_WIDTH,
            cap = StrokeCap.Round,
        )
    }
    drawCircle(ClockSun, radius = whole * SUN_SHARE)
    listOf(-1, 1).forEach { side ->
        drawCircle(
            ClockDial,
            radius = whole * EYE_SHARE,
            center = center + Offset(side * whole * EYE_ASIDE, -whole * EYE_UP),
        )
    }
    val mouth = Size(whole * MOUTH_SHARE, whole * MOUTH_SHARE)
    drawArc(
        ClockDial,
        startAngle = SMILE_FROM,
        sweepAngle = SMILE_SWEEP,
        useCenter = false,
        topLeft = center - Offset(mouth.width / 2, mouth.height / 2),
        size = mouth,
        style = Stroke(whole * SMILE_WIDTH, cap = StrokeCap.Round),
    )
}

private const val PHASE_FADE_MS = 2_000
private const val RISE_MS = 900
private const val RISES_FROM = 0.6f
private const val TOP_DEGREES = -90f
private const val FULL_TURN = 360f
private const val WEDGE_SHARE = 0.84f
private const val HUB_SHARE = 0.03f
private const val PAUSED_ALPHA = 0.4f
private const val PAUSE_ROUND = 0.23f
private const val PAUSE_EDGE = 0.02f
private const val PAUSE_BAR_WIDE = 0.075f
private const val PAUSE_BAR_HIGH = 0.23f
private const val PAUSE_BAR_ASIDE = 0.07f
private const val DOTS = 12
private const val DOTS_TO_A_BIG_ONE = 3
private const val DOTS_AT = 0.46f
private const val DOT_SHARE = 0.008f
private const val BIG_DOT_SHARE = 0.015f
private const val RAY_FROM = 0.29f
private const val RAY_TO = 0.37f
private const val RAY_WIDTH = 0.035f
private const val SUN_SHARE = 0.23f
private const val EYE_SHARE = 0.022f
private const val EYE_ASIDE = 0.075f
private const val EYE_UP = 0.045f
private const val MOUTH_SHARE = 0.22f
private const val SMILE_FROM = 25f
private const val SMILE_SWEEP = 130f
private const val SMILE_WIDTH = 0.02f
