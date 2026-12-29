@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.CountRound
import com.dewijones92.totum.kids.R
import com.dewijones92.totum.theme.KidsLight
import com.dewijones92.totum.theme.KidsWagons
import com.dewijones92.totum.theme.KidsWindows

internal object CountLook : GameLook<CountRound>(CountRound::class) {
    override val drawn = "🔢"
    override val title = R.string.kids_game_count
    override val detail = R.string.kids_game_count_detail
    override val place = Place.SEASIDE

    @Composable
    override fun BoxScope.Tile(side: Dp, poses: Poses, land: Land) = repeat(3) { nth ->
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
    override fun Playing(round: CountRound, clock: FloatState, onTap: (Int) -> Unit) {
        val feedback = LocalFeedback.current
        PictureGrid(round.wagons) { spot, size ->
            val number = (round.counted.indexOf(spot) + 1).takeIf { it > 0 }
            val drawn = round.thingAt(spot)
            val tint = when {
                number != null -> COUNTED
                round.groupOf(spot) == 1 -> SECOND_GROUP
                else -> COUNTED_NOT_YET
            }
            PictureCard(
                spot = spot,
                size = size,
                drawn = drawn,
                spoken = number?.toString() ?: drawn,
                clock = clock,
                onTap = { onTap(spot) },
                language = round.language,
                word = number?.let { round.numbers[it - 1].clip(round.language) },
                window = KidsWindows[tint],
                number = number,
                mark = markOf(round, spot, feedback),
            )
        }
    }

    override fun landscape(round: CountRound): Place = if (round.thing == "🦕") Place.VALLEY else Place.SEASIDE
}

private const val COUNTED_NOT_YET = 1
private const val COUNTED = 0
private const val SECOND_GROUP = 3
