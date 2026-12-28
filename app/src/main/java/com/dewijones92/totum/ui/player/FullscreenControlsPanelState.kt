package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.dewijones92.totum.common.Diag

@Stable
internal class FullscreenControlsPanelState {
    var open by mutableStateOf(false)
        private set

    fun open(itemId: String) {
        Diag.log("fullscreen", "dewidebug fullscreen controls opened [item=$itemId]")
        open = true
    }

    fun close(itemId: String) {
        Diag.log("fullscreen", "dewidebug fullscreen controls closed [item=$itemId]")
        open = false
    }

    fun closeSilently() {
        open = false
    }
}

@Composable
internal fun rememberFullscreenControlsPanelState(
    fullscreen: Boolean,
    gestureLocked: Boolean,
): FullscreenControlsPanelState {
    val state = remember { FullscreenControlsPanelState() }
    LaunchedEffect(gestureLocked, fullscreen) { if (gestureLocked || !fullscreen) state.closeSilently() }
    return state
}
