package com.dewijones92.totum.ui.player

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalConfiguration
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.PlaybackState

internal enum class FullscreenMode { WINDOWED, MANUAL, ROTATED }

/**
 * The mode after the device turned, a video arrived or went, or the padlock changed.
 * Turning to landscape opens a video fullscreen, and turning back closes what turning opened.
 * While the padlock is on ([GestureLock]) turning back closes nothing, because the windowed
 * player has no lock: a child turning the tablet would be out of fullscreen with every control
 * live. Unlocking in portrait then closes it, as turning would have.
 */
internal fun fullscreenModeAfter(
    mode: FullscreenMode,
    orientation: Int,
    hasVideo: Boolean,
    gestureLocked: Boolean,
): FullscreenMode {
    val opens = orientation == Configuration.ORIENTATION_LANDSCAPE && hasVideo && mode == FullscreenMode.WINDOWED
    val closes = orientation == Configuration.ORIENTATION_PORTRAIT && mode == FullscreenMode.ROTATED && !gestureLocked
    return when {
        opens -> FullscreenMode.ROTATED
        closes -> FullscreenMode.WINDOWED
        else -> mode
    }
}

@Composable
internal fun rememberFullscreenMode(state: PlaybackState, gestureLocked: Boolean): MutableState<FullscreenMode> {
    val mode = rememberSaveable { mutableStateOf(FullscreenMode.WINDOWED) }
    val orientation = LocalConfiguration.current.orientation
    LaunchedEffect(orientation, state.hasVideo, gestureLocked) {
        val before = mode.value
        val after = fullscreenModeAfter(before, orientation, state.hasVideo, gestureLocked)
        val portrait = orientation == Configuration.ORIENTATION_PORTRAIT
        if (after != before || (portrait && before == FullscreenMode.ROTATED)) {
            Diag.log(
                "fullscreen",
                "rotation: $before -> $after [portrait=$portrait gestureLocked=$gestureLocked " +
                    "item=${state.itemId.value} hasVideo=${state.hasVideo}]",
            )
        }
        mode.value = after
    }
    return mode
}

/**
 * Asks for the player when a video plays in landscape. [onOpen] is told whether the phone was turned, or its video
 * came, just now. If not, only what lay over the shell has gone, and a page may have been opened in its place.
 */
@Composable
internal fun OpenVideoOnLandscape(
    hasVideo: Boolean,
    itemId: String?,
    enabled: Boolean,
    onOpen: (turned: Boolean) -> Unit,
) {
    val orientation = LocalConfiguration.current.orientation
    val seen = remember { mutableStateOf<Pair<Int, Boolean>?>(null) }
    LaunchedEffect(orientation, hasVideo, enabled) {
        val now = orientation to hasVideo
        val turned = seen.value != now
        seen.value = now
        if (orientation == Configuration.ORIENTATION_LANDSCAPE && hasVideo && enabled) {
            Diag.log("fullscreen", "landscape video asks for the player from the shell: item=$itemId turned=$turned")
            onOpen(turned)
        }
    }
}
