package com.dewijones92.totum.clock

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.reminders.kit.SoundRoom

class LoweredPlayback(
    private val playback: PlaybackController,
    private val otherApps: SoundRoom,
) : SoundRoom {
    private var lowered = false
    private var taken = false

    override fun take() {
        if (taken) return
        taken = true
        val playing = playback.state.value
        val here = playing != null && playing.isPlaying && playing.castDeviceName == null && !playing.onCastDevice
        if (here) {
            lowered = true
            Diag.log(ClockController.TAG, "dewidebug clock sound: our own player goes on, at $LOWERED of its loudness")
            playback.setFadeLevel(LOWERED)
        } else {
            Diag.log(
                ClockController.TAG,
                "dewidebug clock sound: nothing of ours plays here (cast=${playing?.castDeviceName != null}); " +
                    "other apps are asked to lower theirs",
            )
            otherApps.take()
        }
    }

    override fun giveBack() {
        if (!taken) return
        taken = false
        if (lowered) {
            lowered = false
            playback.setFadeLevel(FULL)
            Diag.log(ClockController.TAG, "dewidebug clock sound over: our own player is at its old loudness")
        } else {
            otherApps.giveBack()
        }
    }

    companion object {
        const val LOWERED = 0.25f
        const val FULL = 1f
    }
}
