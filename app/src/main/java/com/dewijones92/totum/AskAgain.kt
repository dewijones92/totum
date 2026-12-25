package com.dewijones92.totum

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filter

internal suspend fun askAgainWhenAScreenShows(
    shown: StateFlow<Boolean>,
    tag: String,
    what: String,
    refused: () -> Boolean,
    ask: () -> Unit,
) {
    shown.filter { it }.collect {
        if (refused()) {
            Diag.log(tag, "dewidebug $what was refused in the background; a screen of ours shows, so asking again")
            ask()
        }
    }
}
