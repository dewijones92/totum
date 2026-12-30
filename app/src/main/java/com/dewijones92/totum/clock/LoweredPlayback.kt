package com.dewijones92.totum.clock

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.reminders.kit.SoundRoom

class LoweredPlayback(
    private val playback: PlaybackController,
    private val otherApps: SoundRoom,
) : SoundRoom {
    private var lowered: AutoCloseable? = null
    private var taken = false

    override fun take() {
        if (taken) return
        taken = true
        val playing = playback.state.value
        val here = playing != null && playing.isPlaying && playing.castDeviceName == null && !playing.onCastDevice
        if (here) {
            Diag.log(ClockController.TAG, "dewidebug clock sound: our own player goes on, lowered")
            lowered = playback.lowerForASound()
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
        val ours = lowered
        lowered = null
        if (ours != null) {
            ours.close()
            Diag.log(ClockController.TAG, "dewidebug clock sound over: it no longer lowers our own player")
        } else {
            otherApps.giveBack()
        }
    }
}
