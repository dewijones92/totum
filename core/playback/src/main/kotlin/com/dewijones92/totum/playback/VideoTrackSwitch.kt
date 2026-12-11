package com.dewijones92.totum.playback

import androidx.media3.common.C
import androidx.media3.common.Player

internal object VideoTrackSwitch {

    fun disabled(player: Player): Boolean =
        player.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_VIDEO)

    fun set(player: Player, disabled: Boolean): Boolean {
        if (disabled(player) == disabled) return false
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, disabled)
            .build()
        return true
    }

    fun itemListensOnly(player: Player): Boolean =
        player.currentMediaItem?.requestMetadata?.extras?.getBoolean(EXTRA_AUDIO_ONLY) == true
}
