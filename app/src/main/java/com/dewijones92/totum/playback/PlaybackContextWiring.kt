package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.titleOf
import com.dewijones92.totum.kidlock.KidRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal fun contextOf(
    modes: List<ActiveMode>,
    next: NextAfter,
    live: PlayingLive = PlayingLive.NO,
): PlaybackContext = PlaybackContext(
    repeatOne = ActiveMode.RepeatOne in modes,
    nextTitle = (next.line as? NextLine.Queued)?.title,
    explorePicksNext = next.line is NextLine.ExplorePicks,
    nextAfter = next.after?.value,
    live = live,
)

private fun nextLineInputsFor(c: AppContainer): Flow<NextLineInputs> {
    val queue = c.playbackQueue
    val queueFacts = combine(queue.state, queue.nowPlaying) { snapshot, playing -> snapshot to playing?.item }
    val modes = combine(effectiveRepeatFor(c), c.activeModes) { repeat, active ->
        repeat to (ActiveMode.Explore in active)
    }
    val stops = combine(
        c.appPreferences.settings.map { it.autoPlayNext }.distinctUntilChanged(),
        c.kidLock.playsForKids,
        c.sleepTimer.state,
    ) { autoPlay, locked, _ -> KidRules.autoPlay(locked, autoPlay) }
    return combine(queueFacts, modes, stops) { (snapshot, playing), (repeat, explore), autoPlay ->
        NextLineInputs(snapshot, playing, repeat, autoPlay, explore, c.sleepTimer.stopsAfterItem)
    }
}

internal fun nextLineFor(c: AppContainer): Flow<NextAfter> {
    val shield = c.aiFeatures.spoilerShield
    return combine(nextLineInputsFor(c), shield.state) { inputs, _ ->
        NextAfter(inputs.playing?.id, nextLineOf(inputs, c.playbackQueue.passOver, shield::titleOf))
    }.distinctUntilChanged()
}

internal fun queueStaysAfter(c: AppContainer, ended: Flow<PlaybackEvent.Ended?>): Flow<MediaItemId?> =
    combine(ended, nextLineInputsFor(c)) { end, inputs ->
        end?.itemId?.takeIf { staysOnlyForAutoPlay(it, inputs, c.playbackQueue.passOver) }
    }.distinctUntilChanged()

internal fun startPlaybackContext(c: AppContainer) {
    c.applicationScope.launch {
        combine(c.activeModes, nextLineFor(c), playingLive(c), ::contextOf)
            .distinctUntilChanged()
            .collect { context ->
                Diag.log("playback", "dewidebug playback context for the session: $context")
                c.playbackController.setPlaybackContext(context)
            }
    }
}
