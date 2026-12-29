package com.dewijones92.totum.cast

import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.PlaysOn
import com.dewijones92.totum.playback.WentAway
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** What happens to the item that plays when a Chromecast takes it over, or gives it back. */
internal enum class AfterTheMove { NOTHING, REPLAY, REPLAY_UNLESS_RIGHT }

/** [otherFile]: a karaoke song that plays from the file with the singer although that one is off, or the reverse. */
internal fun afterTheMove(state: PlaybackState, onTv: Boolean, otherFile: Boolean): AfterTheMove = when {
    !onTv && state.onCastDevice -> AfterTheMove.NOTHING
    onTv && otherFile && !state.hasEnded -> AfterTheMove.REPLAY
    !state.replayable -> AfterTheMove.NOTHING
    onTv -> AfterTheMove.REPLAY_UNLESS_RIGHT
    else -> AfterTheMove.REPLAY
}

/** The end of a Chromecast's session moves nothing to the phone when a device of another kind has the item by then. */
internal fun anotherDeviceHas(there: PlaysOn?): Boolean =
    there != null && there.way != SendWay.UNKNOWN && there.way != SendWay.CHROMECAST

/**
 * Whether a Chromecast's session ended because another device has its item. The end can be heard here before the
 * service has said where the item plays now, so that word is waited for.
 */
internal suspend fun leftForAnotherDevice(playsOn: StateFlow<PlaysOn?>): Boolean {
    withTimeoutOrNull(SAID_WITHIN_MS) { playsOn.first { it?.way != SendWay.CHROMECAST } }
    return anotherDeviceHas(playsOn.value)
}

private const val SAID_WITHIN_MS = 2_000L

/** On the way back from a TV that went away by itself nobody asked to hear the item here, so it waits (ADR 336). */
internal fun asItWaits(before: PlaybackState?, gone: WentAway?): PlaybackState? =
    if (gone == null || gone.itemId != before?.itemId) {
        before
    } else {
        before.copy(positionMs = gone.atMs, wantsToPlay = false, isPlaying = false)
    }

internal val PlaybackState.replayable: Boolean
    get() = !hasEnded && !live && kind != MediaKind.PODCAST
