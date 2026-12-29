package com.dewijones92.totum.cast

import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.playback.PlaybackState

/** What happens to the item that plays when a Chromecast takes it over, or gives it back. */
internal enum class AfterTheMove { NOTHING, REPLAY, REPLAY_UNLESS_RIGHT }

/** [otherFile]: a karaoke song that plays from the file with the singer although that one is off, or the reverse. */
internal fun afterTheMove(state: PlaybackState, onTv: Boolean, otherFile: Boolean): AfterTheMove = when {
    onTv && otherFile && !state.hasEnded -> AfterTheMove.REPLAY
    !state.replayable -> AfterTheMove.NOTHING
    onTv -> AfterTheMove.REPLAY_UNLESS_RIGHT
    else -> AfterTheMove.REPLAY
}

internal val PlaybackState.replayable: Boolean
    get() = !hasEnded && !live && kind != MediaKind.PODCAST
