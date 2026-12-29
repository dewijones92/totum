@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.FindRound
import com.dewijones92.totum.kids.R
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsSun
import com.dewijones92.totum.theme.KidsTrunk
import kotlin.math.sin

internal object FindLook : GameLook<FindRound>(FindRound::class) {
    override val drawn = "🔍"
    override val title = R.string.kids_game_find
    override val detail = R.string.kids_game_find_detail
    override val place = Place.VALLEY

    @Composable
    override fun BoxScope.Tile(side: Dp, poses: Poses, land: Land) {
        Drawn("🐯", side * 0.56f, Modifier.align(BiasAlignment(-0.3f, 0.95f)).posed { poses.of(Manner.HOP, 1) })
        Spacer(Modifier.fillMaxSize().drawBehind { grass(poses.clock.floatValue, land.leaf.last()) })
        Spacer(
            Modifier.align(BiasAlignment(0.75f, 0.1f)).size(side * 0.44f).drawBehind {
                magnifier(sin(poses.clock.floatValue * 0.8f) * size.width * 0.12f)
            },
        )
    }

    @Composable
    override fun Playing(round: FindRound, clock: FloatState, onTap: (Int) -> Unit) =
        Pictures(round, round.choices.ifEmpty { listOf(round.questions.last().target) }, clock, onTap)

    override fun landscape(round: FindRound): Place = placeOf(round.questions.first().target.word.set)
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
