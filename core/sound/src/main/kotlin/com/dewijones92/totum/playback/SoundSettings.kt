package com.dewijones92.totum.playback

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable

/** What a person chose for the sound: of a player of the Pi, and of the pieces that a phone makes for a device. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class SoundSettings(
    val skipSilence: Boolean = false,
    val boost: VolumeBoost = VolumeBoost.OFF,
    @EncodeDefault(EncodeDefault.Mode.NEVER)
    val audioOnly: Boolean = false,
) {
    val changesSound: Boolean get() = skipSilence || boost != VolumeBoost.OFF
}
