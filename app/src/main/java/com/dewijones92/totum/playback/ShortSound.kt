package com.dewijones92.totum.playback

import android.media.AudioAttributes
import android.media.MediaPlayer

/** Plays a sound of a few seconds. A player that cannot start is let go, because Android has only so many. */
internal class ShortSound(
    private val attributes: AudioAttributes,
    private val newPlayer: () -> MediaPlayer = ::MediaPlayer,
) {
    fun start(
        open: MediaPlayer.() -> Unit,
        over: (MediaPlayer) -> Unit,
        broken: (player: MediaPlayer, what: Int, extra: Int) -> Unit,
    ): Result<MediaPlayer> {
        val player = newPlayer()
        return runCatching {
            player.apply {
                setAudioAttributes(attributes)
                open()
                setOnCompletionListener(over)
                setOnErrorListener { stopped, what, extra ->
                    broken(stopped, what, extra)
                    true
                }
                prepare()
                start()
            }
        }.onFailure { player.release() }
    }
}
