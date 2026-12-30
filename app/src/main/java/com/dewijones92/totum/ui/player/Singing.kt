package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.PlaybackState

/** Whether the big words are open. They stay so from song to song, and give way to a picture and to what is no song. */
internal class Singing(val on: Boolean, val open: (() -> Unit)?, val close: () -> Unit)

@Composable
internal fun rememberSinging(state: PlaybackState): Singing {
    var wanted by rememberSaveable { mutableStateOf(false) }
    val links = LocalPlayerLinks.current
    val hasWords = links.lyrics != null
    val giveWay = state.hasVideo || (links.itemId == state.itemId && !hasWords)
    LaunchedEffect(giveWay) { if (giveWay) wanted = false }
    val set: (Boolean) -> Unit = remember {
        {
            Diag.log("words", "dewidebug the big words are ${if (it) "opened" else "closed"}")
            wanted = it
        }
    }
    return remember(wanted, giveWay, hasWords, set) {
        Singing(
            on = wanted && !giveWay,
            open = { set(true) }.takeIf { hasWords && !giveWay },
            close = { set(false) },
        )
    }
}
