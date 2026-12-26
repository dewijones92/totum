package com.dewijones92.totum.playback

import com.dewijones92.totum.queue.PlaybackQueue
import com.dewijones92.totum.settings.AppPreferences
import com.dewijones92.totum.settings.PlaybackMode

internal fun dataSaverSound(
    queue: PlaybackQueue,
    controller: PlaybackController,
    preferences: AppPreferences,
): MeteredAudioSwitch.Sound {
    fun onAScreen() = controller.playsOn.value?.showsPictures == true
    fun soundThere() = queue.pictureRule.listening(queue.nowPlaying.value?.item?.id)
    return MeteredAudioSwitch.Sound(
        switchTo = {
            val there = onAScreen()
            if (there && !soundThere()) return@Sound false
            if (!there) preferences.setPlaybackMode(PlaybackMode.AUDIO)
            val state = controller.state.value
            queue.replayCurrent(state?.positionMs ?: 0L, expected = state?.itemId, askedBy = "data-saver")
        },
        isChosen = {
            if (onAScreen()) soundThere() else preferences.settings.value.playbackMode == PlaybackMode.AUDIO
        },
    )
}
