@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsShade
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsTrunk
import com.dewijones92.totum.theme.KidsWagons
import com.dewijones92.totum.theme.KidsWindows
import kotlin.math.sin

@Composable
internal fun GameChooser(games: List<Game>, night: Boolean, clock: FloatState, onChoose: (Game) -> Unit) =
    Grid(games.size, tallest = 1.35f) { spot, size -> World(games[spot], spot, size, night, clock, onChoose) }

@Composable
private fun World(
    game: Game,
    spot: Int,
    size: DpSize,
    night: Boolean,
    clock: FloatState,
    onChoose: (Game) -> Unit,
) {
    val title = stringResource(game.title)
    val side = minOf(size.width, size.height)
    val shape = RoundedCornerShape(side * 0.2f)
    val lively = rememberLively()
    Box(
        Modifier
            .size(size)
            .testTag("$KIDS_CARD_TAG$spot")
            .semantics { contentDescription = title }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                onChoose(game)
            }
            .shadow(side * 0.06f, shape, ambientColor = KidsShade, spotColor = KidsShade)
            .clip(shape),
    ) {
        Scenery(placeOf(game), Air(night || game == Game.PAIRS), clock)
        val poses = Poses(clock, lively)
        when (game) {
            Game.LISTEN -> Listening(side, poses)
            Game.FIND -> Finding(side, poses, landOf(placeOf(game), Air(night)))
            Game.COUNT -> Counting(side, poses)
            Game.PAIRS -> Pairing(side, poses)
        }
        Spacer(Modifier.matchParentSize().border(side * 0.03f, KidsLight, shape))
    }
}

private class Poses(val clock: FloatState, val lively: Lively) {
    fun of(manner: Manner, seed: Int): Pose = poseOf(manner, lively.at, clock.floatValue, seed)
}

@Composable
private fun BoxScope.Listening(side: Dp, poses: Poses) {
    Drawn(
        "🐮",
        side * 0.62f,
        Modifier.align(BiasAlignment(-0.15f, 0.86f)).posed { poses.of(Manner.HOP, 0) },
    )
    Spacer(Modifier.align(BiasAlignment(0.92f, 0.35f)).size(side * 0.3f).drawBehind { waves(poses.clock.floatValue) })
}

@Composable
private fun BoxScope.Finding(side: Dp, poses: Poses, land: Land) {
    Drawn("🐯", side * 0.56f, Modifier.align(BiasAlignment(-0.3f, 0.95f)).posed { poses.of(Manner.HOP, 1) })
    Spacer(Modifier.fillMaxSize().drawBehind { grass(poses.clock.floatValue, land.leaf.last()) })
    Spacer(
        Modifier.align(BiasAlignment(0.75f, 0.1f)).size(side * 0.44f).drawBehind {
            magnifier(sin(poses.clock.floatValue * 0.8f) * size.width * 0.12f)
        },
    )
}

@Composable
private fun BoxScope.Counting(side: Dp, poses: Poses) = repeat(3) { nth ->
    val across = -0.95f + nth * 0.95f
    Drawn(
        "🦆",
        side * 0.36f,
        Modifier.align(BiasAlignment(across, 0.9f - 0.12f * (nth % 2))).posed { poses.of(Manner.HOP, nth * 2) },
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.align(BiasAlignment(across * 0.86f, 0.02f - 0.1f * (nth % 2)))
            .size(side * 0.23f)
            .shadow(side * 0.02f, CircleShape)
            .drawBehind { drawCircle(KidsLight) },
    ) { Letters("${nth + 1}", side * 0.15f, colour = KidsWagons[(nth + 3) % KidsWagons.size].last()) }
}

@Composable
private fun BoxScope.Pairing(side: Dp, poses: Poses) =
    listOf(-1f, 1f).forEachIndexed { nth, way ->
        Box(
            Modifier.align(Alignment.Center)
                .offset(x = side * 0.19f * way, y = side * (0.16f + 0.08f * way))
                .rotate(8f * way)
                .size(side * 0.47f),
        ) {
            CardFace(nth, side * 0.47f, "🦊", poses.clock, poses.lively, KidsWindows.last(), faceDown = nth == 1)
        }
    }

private fun DrawScope.waves(seconds: Float) = repeat(3) { nth ->
    val out = (nth + (seconds * 0.7f) % 1f) / 3f
    val side = size.width * (0.3f + 0.7f * out)
    drawArc(
        color = KidsLight,
        startAngle = -45f,
        sweepAngle = 90f,
        useCenter = false,
        topLeft = Offset(-side / 2, center.y - side / 2),
        size = Size(side, side),
        alpha = 1f - out * 0.8f,
        style = Stroke(size.width * 0.09f, cap = StrokeCap.Round),
    )
}

private fun DrawScope.grass(seconds: Float, colour: Color) = repeat(BLADES) { nth ->
    val foot = nth * size.width / (BLADES - 1)
    val half = size.width * 0.07f
    val tip = Offset(
        foot + sin(seconds * 1.2f + nth) * size.width * 0.03f,
        size.height - size.width * (0.3f + 0.07f * (nth % 3)),
    )
    val blade = Path().apply {
        moveTo(foot - half, size.height)
        quadraticTo(foot - half * 0.3f, (size.height + tip.y) / 2, tip.x, tip.y)
        quadraticTo(foot + half * 0.5f, (size.height + tip.y) / 2, foot + half, size.height)
        close()
    }
    drawPath(blade, colour)
}

private fun DrawScope.magnifier(slid: Float) {
    val middle = Offset(size.width * 0.42f + slid, size.height * 0.4f)
    val radius = size.width * 0.33f
    drawLine(
        color = KidsTrunk,
        start = middle + Offset(radius * 0.75f, radius * 0.75f),
        end = middle + Offset(radius * 1.5f, radius * 1.5f),
        strokeWidth = size.width * 0.11f,
        cap = StrokeCap.Round,
    )
    drawCircle(KidsLight, radius, middle, alpha = 0.35f)
    drawCircle(KidsSun, radius, middle, style = Stroke(size.width * 0.09f))
}

private const val BLADES = 13
