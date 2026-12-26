package com.dewijones92.totum.ui.kids

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.FloatState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Game
import com.dewijones92.totum.kids.KidsVoice

internal data class Room(val wide: Boolean, val train: Dp, val friends: Int, val stage: Stage)

internal class Look(val land: Land, val clock: FloatState, val room: Room)

@Composable
internal fun roomIn(whole: Constraints): Room {
    val insets = WindowInsets.safeDrawing
    val direction = LocalLayoutDirection.current
    return with(LocalDensity.current) {
        val wide = whole.maxWidth - insets.getLeft(this, direction) - insets.getRight(this, direction)
        val high = whole.maxHeight - insets.getTop(this) - insets.getBottom(this)
        val train = tallestTrain(high.toDp())
        Room(
            wide = wide > high,
            train = train,
            friends = roomFor(wide.toDp()),
            stage = Stage(wide.toFloat(), high.toFloat(), train.toPx()),
        )
    }
}

@Composable
internal fun Station(
    games: List<Game>,
    night: Boolean,
    halt: Halt,
    look: Look,
    voice: KidsVoice,
    onChoose: (Game) -> Unit,
) {
    val stage = look.room.stage
    val sides = if (look.room.wide) CORNER else EDGE
    val top = if (look.room.wide) EDGE else CORNER
    val largest = if (look.room.wide) SMALLEST_FRIEND else LARGEST_FRIEND
    val friends = halt.friends.take(look.room.friends)
    val field = friends.takeIf { it.isNotEmpty() }
        ?.let { Field(stage, it.size, with(LocalDensity.current) { largest.toPx() }) }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).padding(horizontal = sides).padding(top = top, bottom = GAP)) {
                Tiles(games, night, look.clock, there = halt.travelling == null, onChoose)
            }
            if (field != null) Spacer(Modifier.height(with(LocalDensity.current) { field.side.toDp() }))
            Train(
                wagons = halt.aboard.size,
                aboard = halt.aboard,
                land = look.land,
                clock = look.clock,
                rolling = Rolling(
                    rest = stage.atRest(halt.aboard.size),
                    shot = { halt.shot(stage) },
                    by = { halt.trip?.way?.value ?: 0f },
                    gone = { wagon -> halt.trip?.gone(wagon) == true },
                ),
            )
        }
        if (field != null) Meadow(halt, friends, field, stage, look.clock, voice)
    }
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
