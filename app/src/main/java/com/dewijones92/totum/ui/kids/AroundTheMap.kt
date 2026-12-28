@file:Suppress("MagicNumber")

package com.dewijones92.totum.ui.kids

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.kids.Chapter
import com.dewijones92.totum.kids.Dot

@Composable
internal fun AroundTheMap(
    travels: Travels,
    world: Chapter,
    look: Look,
    board: Board,
    onCall: (Dot) -> Unit,
    onTurn: (Chapter) -> Unit,
) = Box(Modifier.fillMaxSize().safeDrawingPadding()) {
    val mango = LocalMango.current
    val train = travels.voyage.train.chapter
    val low = look.room.low
    val (away, side) = if (low) 8.dp to SIGN else EDGE to CORNER

    @Composable
    fun ToWorld(to: Chapter?, forward: Boolean, modifier: Modifier = Modifier) {
        if (to == null) return
        val calls = if (forward) train > world else train < world
        val where = Modifier.onPlaced {
            val middle = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height / 2f)
            if (calls) onCall(board.dot(middle - (mango?.boardAt ?: Offset.Zero)))
        }
        WorldSign(to, forward, if (look.room.wide) side else SIGN, modifier.then(where), calls) { onTurn(to) }
    }
    val back = world.before()
    val on = world.afterIn(travels.voyage)
    if (board.high > board.wide) {
        Column(Modifier.align(Alignment.TopEnd).padding(away), Arrangement.spacedBy(8.dp)) {
            ToTheAlbum(travels, Modifier.size(side))
            ToTheBox(travels, Modifier.size(side))
        }
        ToWorld(back, forward = false, Modifier.align(BiasAlignment(-1f, -0.3f)).padding(horizontal = 4.dp))
        ToWorld(on, forward = true, Modifier.align(BiasAlignment(1f, 0.56f)).padding(horizontal = 4.dp))
    } else {
        Row(Modifier.align(Alignment.TopStart).padding(away), Arrangement.spacedBy(8.dp)) {
            ToTheAlbum(travels, Modifier.size(side))
            ToWorld(back, forward = false)
        }
        Row(Modifier.align(Alignment.TopEnd).padding(away), Arrangement.spacedBy(8.dp)) {
            if (!low) ToWorld(on, forward = true)
            ToTheBox(travels, Modifier.size(side))
        }
        if (low) ToWorld(on, forward = true, Modifier.align(Alignment.BottomEnd).padding(4.dp))
    }
}
