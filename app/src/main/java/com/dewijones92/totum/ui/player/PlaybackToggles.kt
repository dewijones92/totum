package com.dewijones92.totum.ui.player

import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.karaoke.PartsState
import com.dewijones92.totum.karaoke.SongPart
import com.dewijones92.totum.karaoke.TrackVolumes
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
    /** Only for a karaoke song that plays on this phone and whose parts the page has. */
    val volumes: VolumesControl? = null,
)

data class SingerSwitch(val on: Boolean, val onSet: (Boolean) -> Unit)

/** [changed] is false while a song is as loud in each part as the page made it. */
data class VolumesControl(
    val now: TrackVolumes,
    val changed: Boolean,
    val parts: Set<SongPart>,
    val state: PartsState?,
    val onLook: () -> Unit = {},
    /** Each step of a finger on a slider, and [onLetGo] when it is taken off. */
    val onSet: (TrackVolumes?) -> Unit = {},
    val onLetGo: () -> Unit = {},
)
