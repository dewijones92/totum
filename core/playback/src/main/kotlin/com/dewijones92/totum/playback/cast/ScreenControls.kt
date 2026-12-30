package com.dewijones92.totum.playback.cast

import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.SkipDirection

@UnstableApi
internal class ScreenControls(
    private val session: ScreenSession,
    private val whoPlays: (Player) -> String,
) {
    fun run(id: String, command: ScreenTransportCommand) {
        val target = session.current()
        if (target == null) {
            Diag.warn(TAG, "dewidebug ${command.words} from the PC screen page ($id): no player yet; nothing done")
            return
        }
        Diag.log(
            TAG,
            "dewidebug ${command.words} from the PC screen page ($id) on the ${whoPlays(target)} " +
                "[before: playWhenReady=${target.playWhenReady} state=${target.playbackState} " +
                "position=${target.currentPosition}ms item=${target.currentMediaItem?.mediaId ?: "none"}]",
        )
        command.runOn(transportOn(target))
    }

    private fun transportOn(target: Player) = object : ScreenTransport {
        override fun playPause() {
            Util.handlePlayPauseButtonAction(target)
        }

        override fun back() = jump(target::seekBack)

        override fun forward() = jump(target::seekForward)

        override fun seekTo(positionMs: Long) = jump { target.seekTo(positionMs) }

        override fun skip(next: Boolean) =
            session.skip(if (next) SkipDirection.NEXT else SkipDirection.PREVIOUS, "the PC screen page")
    }

    private fun jump(move: () -> Unit) {
        move()
        session.jumped()
    }

    private companion object {
        const val TAG = "screen"
    }
}
