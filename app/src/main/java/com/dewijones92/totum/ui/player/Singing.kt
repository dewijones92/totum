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

/** Whether the big words are open. They stay open from song to song, and give way to a picture. */
internal class Singing(val on: Boolean, val open: (() -> Unit)?, val close: () -> Unit)

@Composable
internal fun rememberSinging(state: PlaybackState): Singing {
    var wanted by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.hasVideo) { if (state.hasVideo) wanted = false }
    val hasWords = LocalPlayerLinks.current.lyrics != null
    val set: (Boolean) -> Unit = remember {
        {
            Diag.log("words", "dewidebug the big words are ${if (it) "opened" else "closed"}")
            wanted = it
        }
    }
    return remember(wanted, state.hasVideo, hasWords, set) {
        Singing(
            on = wanted && !state.hasVideo,
            open = { set(true) }.takeIf { hasWords && !state.hasVideo },
            close = { set(false) },
        )
    }
}
