package com.dewijones92.totum.playback.cast.tv

import com.dewijones92.totum.common.Diag

/** A key of the TV's own remote, for what is in front. The phone or the home server does what only it can do. */
internal fun TvSession.press(key: TvKey) {
    val playing = player.now().playing
    when (key) {
        TvKey.PLAY_PAUSE -> if (playing) pause() else play()
        TvKey.PLAY -> if (!playing) play()
        TvKey.PAUSE -> if (playing) pause()
        TvKey.BACK -> ask("back") {}
        TvKey.FORWARD -> ask("forward") {}
        TvKey.PREVIOUS -> ask("previous") {}
        TvKey.NEXT -> ask("next") {}
    }
}

/** The home server can be silent for minutes, so the TV pauses by itself, and home hears of it in the next report. */
private fun TvSession.pause() {
    if (homeKey == null) return ask("playpause") { player.pause() }
    isPausedHere = true
    here("pause") { player.pause() }
}

private fun TvSession.play() {
    val mayBeHeard = inTouch && !isPausedHere
    if (homeKey == null || mayBeHeard) return ask("playpause") { player.play() }
    isPausedHere = false
    here("play") { player.play() }
}

private fun TvSession.here(what: String, work: () -> Unit) {
    Diag.log("tv-receiver", "dewidebug the remote: $what what comes from home, here and at once [in touch=$inTouch]")
    asked.set(true)
    work()
    reportSoon()
}
