@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import com.dewijones92.totum.kids.Cargo
import com.dewijones92.totum.kids.Met
import com.dewijones92.totum.kids.OnTheWay
import kotlin.math.roundToInt

internal class Track(val board: Board, val driving: Driving, lift: Float) {
    private val upright = board.high > board.wide
    val unit = minOf(board.wide * if (upright) 0.21f else 0.18f, board.high * 0.25f)
    val rail = board.high - lift
    val shot = Shot(unit, board.wide * if (upright) 0.27f else 0.38f, lift)
    val engine = Offset(shot.start + unit * 0.66f, rail)
    private val before = shot.start - board.wide * if (upright) 0.14f else 0.2f

    private fun stands(what: OnTheWay): Float = when (what) {
        OnTheWay.SLEEPER, OnTheWay.FLOCK -> before
        OnTheWay.HALT -> shot.wagonAt(Cargo.GUEST)
        OnTheWay.TUNNEL -> shot.start
        OnTheWay.WATER, OnTheWay.PUDDLE -> engine.x
    }

    private fun beyond(at: Float): Float = (at - driving.now.at) * board.wide

    fun across(met: Met): Float = stands(met.what) - beyond(met.at)

    fun acrossTheEnd(): Float = before - beyond(driving.ride.long)

    fun whereItWaits(met: Met): Offset =
        Offset(stands(met.what), rail - if (met.what == OnTheWay.HALT) unit * PLATFORM else 0f)

    fun isNear(across: Float): Boolean = across > -board.wide * 0.6f && across < board.wide * 2.2f
}

@Composable
internal fun Track.dp(units: Float): Dp = with(LocalDensity.current) { (unit * units).toDp() }

internal fun Modifier.passing(across: () -> Float): Modifier = graphicsLayer { translationX = across() }

internal fun Modifier.beside(
    track: Track,
    side: Dp,
    along: Float = 0f,
    up: Float = 0f,
    across: () -> Float,
): Modifier = offset {
    val left = along * track.unit - side.toPx() / 2
    IntOffset(left.roundToInt(), (track.rail - up * track.unit - side.toPx()).roundToInt())
}.size(side).passing(across)
