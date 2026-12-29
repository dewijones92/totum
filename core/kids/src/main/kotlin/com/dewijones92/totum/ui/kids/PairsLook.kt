@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import com.dewijones92.totum.kids.PairsRound
import com.dewijones92.totum.kids.R
import com.dewijones92.totum.theme.KidsWindows

internal object PairsLook : GameLook<PairsRound>(PairsRound::class) {
    override val drawn = "🃏"
    override val title = R.string.kids_game_pairs
    override val detail = R.string.kids_game_pairs_detail
    override val place = Place.MEADOW
    override val atNight = true

    @Composable
    override fun BoxScope.Tile(side: Dp, poses: Poses, land: Land) =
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

    @Composable
    override fun Playing(round: PairsRound, clock: FloatState, onTap: (Int) -> Unit) {
        val feedback = LocalFeedback.current
        PictureGrid(round.cards.size) { spot, size ->
            val up = round.faceUp(spot)
            val mark = markOf(round, spot, feedback)
            val wobble = if (mark == CardMark.TRY_AGAIN) feedback?.token ?: 0 else 0
            PictureCard(
                spot = spot,
                size = size,
                drawn = round.cards[spot].drawn,
                spoken = if (up) spokenAs(round.cards[spot], round) else stringResource(R.string.kids_card_hidden),
                clock = clock,
                onTap = { onTap(spot) },
                language = round.language,
                word = round.cards[spot].word.clip(round.language).takeIf { up },
                faceDown = !up,
                mark = mark,
                wobbleToken = wobble,
            )
        }
    }

    override fun landscape(round: PairsRound): Place = placeOf(round.cards.first().word.set)
}
