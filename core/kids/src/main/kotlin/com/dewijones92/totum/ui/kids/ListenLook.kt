@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.ListenRound
import com.dewijones92.totum.kids.R
import com.dewijones92.totum.theme.KidsLight

internal object ListenLook : GameLook<ListenRound>(ListenRound::class) {
    override val drawn = "👂"
    override val title = R.string.kids_game_listen
    override val detail = R.string.kids_game_listen_detail
    override val place = Place.MEADOW

    @Composable
    override fun BoxScope.Tile(side: Dp, poses: Poses, land: Land) {
        Drawn(
            "🐮",
            side * 0.62f,
            Modifier.align(BiasAlignment(-0.15f, 0.86f)).posed { poses.of(Manner.HOP, 0) },
        )
        Spacer(
            Modifier.align(BiasAlignment(0.92f, 0.35f)).size(side * 0.3f)
                .drawBehind { waves(poses.clock.floatValue) },
        )
    }

    @Composable
    override fun Playing(round: ListenRound, clock: FloatState, onTap: (Int) -> Unit) =
        Pictures(round, round.pictures, clock, onTap)

    override fun landscape(round: ListenRound): Place = placeOf(round.pictures.first().word.set)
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
