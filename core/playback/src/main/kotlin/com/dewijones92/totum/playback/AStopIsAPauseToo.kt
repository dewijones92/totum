package com.dewijones92.totum.playback

import androidx.media3.common.Player
import com.dewijones92.totum.common.Diag

internal object AStopIsAPauseToo {
    fun before(command: Int, player: Player, who: String) {
        if (command != Player.COMMAND_STOP || !player.playWhenReady) return
        Diag.log(
            "playback",
            "dewidebug stop asked by $who is kept as a pause too, so a rescue still under way cannot start it again",
        )
        player.pause()
    }
}
