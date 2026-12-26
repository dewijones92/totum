package com.dewijones92.totum.ui.kids

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsVoice

internal data class Room(val wide: Boolean, val train: Dp)

internal class Look(val land: Land, val clock: FloatState, val room: Room)

@Composable
internal fun Station(
    games: List<Game>,
    night: Boolean,
    halt: Halt,
    look: Look,
    voice: KidsVoice,
    onChoose: (Game) -> Unit,
) = Column(Modifier.fillMaxSize()) {
    val sides = if (look.room.wide) CORNER else EDGE
    val top = if (look.room.wide) EDGE else CORNER
    Box(Modifier.weight(1f).padding(horizontal = sides).padding(top = top, bottom = GAP)) {
        Tiles(games, night, look.clock, there = halt.travelling == null, onChoose)
    }
    Meadow(halt, look.clock, look.room.train, voice)
    Train(
        wagons = halt.aboard.size,
        aboard = halt.aboard,
        track = look.land.track,
        clock = look.clock,
        tallest = look.room.train,
        travelled = { halt.trip?.way?.value ?: 0f },
    )
}

@Composable
private fun Tiles(games: List<Game>, night: Boolean, clock: FloatState, there: Boolean, onChoose: (Game) -> Unit) =
    AnimatedVisibility(
        visible = there,
        enter = fadeIn(tween(COMES_MS)) + scaleIn(tween(COMES_MS), initialScale = SMALL),
        exit = ExitTransition.None,
        label = "the games come back",
    ) { GameChooser(games, night, clock, onChoose) }

internal val EDGE = 16.dp
internal val CORNER = 72.dp
private val GAP = 8.dp
private const val SMALL = 0.8f
private const val COMES_MS = 250
