package com.dewijones92.totum.playback

import androidx.media3.common.DeviceInfo
import androidx.media3.common.Player

/** The volume of the TV being cast to, or null on the phone itself and on a TV that does not give one. */
internal fun Player.receiverVolume(): CastVolume? = when {
    deviceInfo.playbackType != DeviceInfo.PLAYBACK_TYPE_REMOTE -> null
    !isCommandAvailable(Player.COMMAND_GET_DEVICE_VOLUME) -> null
    else -> CastVolume.of(deviceVolume, deviceInfo.maxVolume, isDeviceMuted)
}
