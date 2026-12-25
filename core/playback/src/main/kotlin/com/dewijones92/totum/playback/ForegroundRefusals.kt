package com.dewijones92.totum.playback

import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSessionService
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals

/** Media3 catches a refused foreground start itself and tells only this listener (ADR 14). */
@UnstableApi
internal class ForegroundRefusals(private val facts: () -> String) : MediaSessionService.Listener {
    private var times = 0

    override fun onForegroundServiceStartNotAllowedException() {
        times++
        Vitals.add("playback.foregroundStartRefused")
        Diag.warn(
            "playback",
            "dewidebug Android refused to start the playback service in the foreground, so its notification is not " +
                "brought up to date [time $times since the service was created; ${facts()}]",
        )
    }
}
