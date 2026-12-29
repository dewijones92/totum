@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.kids.Dot
import com.dewijones92.totum.kids.Noise
import com.dewijones92.totum.kids.Words
import com.dewijones92.totum.theme.KidsInk
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsShade
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@Composable
internal fun MetOnTheWay(board: Board, travels: Travels, flown: () -> Float, onTouch: () -> Unit) {
    Meeting.ALL.forEachIndexed { nth, meeting ->
        key(nth) {
            val near by remember { derivedStateOf { meeting.isNear(flown()) } }
            val surfaces = Modifier.surfacing { meeting.grown(flown()) }
            if (near && meeting.isWhale) {
                Whale(board, nth, travels, surfaces, meeting.lane(board, WHALE, flown), onTouch)
            } else if (near) {
                Cloud(board, nth, surfaces, meeting.lane(board, CLOUD, flown)) {
                    travels.sounds(Noise.PUFF)
                    onTouch()
                }
            }
        }
    }
}

internal class Meeting(private val meets: Float, val isWhale: Boolean) {
    fun isNear(flown: Float): Boolean = abs(meets - flown) < HALF_THE_WINDOW

    fun grown(flown: Float): Float = ((HALF_THE_WINDOW - abs(meets - flown)) / SURFACES).coerceIn(0f, 1f)

    fun lane(board: Board, share: Float, flown: () -> Float): () -> Float = {
        val room = 1f - board.side * share / board.wide
        0.5f + room * 0.5f * ((meets - flown()) / HALF_THE_WINDOW).let { it * it * it }
    }

    companion object {
        val ALL = listOf(0.12f, 0.31f, 0.5f, 0.69f, 0.88f).mapIndexed { nth, meets -> Meeting(meets, nth % 2 == 1) }
        val TIMES: List<Float> = ALL.map { it.meets }
        private const val HALF_THE_WINDOW = 0.13f
        private const val SURFACES = 0.015f
    }
}

private fun Modifier.surfacing(grown: () -> Float): Modifier = graphicsLayer {
    scaleX = grown()
    scaleY = scaleX
}

@Composable
internal fun roomForAWhale(room: Room): Dp =
    maxOf(with(LocalDensity.current) { (room.stage.wide * WHALE).toDp() }, SMALLEST)

@Composable
private fun Whale(
    board: Board,
    nth: Int,
    travels: Travels,
    surfaces: Modifier,
    across: () -> Float,
    onTouch: () -> Unit,
) {
    val side = maxOf(board.share(WHALE), SMALLEST)
    Greeting(
        drawn = "🐳",
        side = side,
        spoken = Words.written(travels.clip("whale")),
        tag = "$KIDS_WHALE_TAG$nth",
        clock = LocalClock.current,
        onTouch = {
            travels.say("whale", after = Noise.SPLASH)
            onTouch()
        },
        modifier = Modifier.standing(board, side) { Dot(across(), 0.99f) }.then(surfaces),
        seed = nth,
    )
}

@Composable
private fun Cloud(board: Board, nth: Int, surfaces: Modifier, across: () -> Float, onTouch: () -> Unit) {
    val side = maxOf(board.share(CLOUD), SMALLEST)
    val lively = rememberLively()
    val shape = remember { cloudPath() }
    val spoken = stringResource(R.string.kids_a_cloud)
    val foot = with(LocalDensity.current) { side.toPx() } / board.high + 0.01f
    Spacer(
        Modifier
            .standing(board, side) { Dot(across(), foot) }
            .then(surfaces)
            .testTag("$KIDS_CLOUD_TAG$nth")
            .semantics { contentDescription = spoken }
            .clickable(remember { MutableInteractionSource() }, indication = null, role = Role.Button) {
                lively.touch()
                onTouch()
            }
            .graphicsLayer()
            .drawBehind { puffing(shape, lively.at) },
    )
}

private fun DrawScope.puffing(shape: Path, moved: Float) {
    val side = size.minDimension
    if (moved < 1f) {
        repeat(PUFFS) { nth ->
            val turn = nth * 2 * PI.toFloat() / PUFFS
            val out = side * (0.16f + 0.42f * moved)
            drawCircle(KidsLight, side * 0.13f * (1f - moved), center + Offset(cos(turn), sin(turn)) * out)
        }
    }
    scale(if (moved < 1f) abs(1f - 2f * moved) else 1f) {
        val large = side / 2.3f
        val at = Offset(center.x - large * 0.485f, center.y + large * 0.145f)
        placed(shape, at + Offset(0f, side * 0.025f), large, KidsShade, alpha = 0.18f)
        placed(shape, at, large, KidsLight)
        listOf(-0.11f, 0.11f).forEach { drawCircle(KidsInk, side * 0.028f, center + Offset(it * side, 0f)) }
        drawArc(
            color = KidsInk,
            startAngle = 20f,
            sweepAngle = 140f,
            useCenter = false,
            topLeft = center + Offset(-side * 0.06f, -side * 0.01f),
            size = Size(side * 0.12f, side * 0.1f),
            style = Stroke(side * 0.02f, cap = StrokeCap.Round),
        )
    }
}

internal const val KIDS_WHALE_TAG = "kids-whale-"
internal const val KIDS_CLOUD_TAG = "kids-cloud-"
private val SMALLEST: Dp = 72.dp
private const val WHALE = 0.27f
private const val CLOUD = 0.24f
private const val PUFFS = 7
