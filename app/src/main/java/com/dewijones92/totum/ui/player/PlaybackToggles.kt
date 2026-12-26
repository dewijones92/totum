package com.dewijones92.totum.ui.player

import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.playback.VolumeBoost

/** The full player's on/off playback preferences, bundled so they thread as one. */
data class PlaybackToggles(
    val skipSilence: Boolean = false,
    val onSetSkipSilence: (Boolean) -> Unit = {},
    val autoPlayNext: Boolean = true,
    val onSetAutoPlayNext: (Boolean) -> Unit = {},
    /** Experimental fast start over SABR. Off by default; it cannot seek yet. */
    val sabrPlayback: Boolean = false,
    val onSetSabrPlayback: (Boolean) -> Unit = {},
    val onSetVolumeBoost: (VolumeBoost) -> Unit = {},
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val onSetRepeatMode: (RepeatMode) -> Unit = {},
    val repeatOptions: List<RepeatMode> = RepeatMode.entries,
    val onKidLock: (() -> Unit)? = null,
    /** Only for a karaoke song that has both versions. */
    val singer: SingerSwitch? = null,
)

data class SingerSwitch(val on: Boolean, val onSet: (Boolean) -> Unit)
