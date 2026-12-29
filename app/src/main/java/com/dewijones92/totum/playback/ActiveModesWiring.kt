package com.dewijones92.totum.playback

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.dailyalarms.WorkAppsStatus
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.di.AppContainer
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.kidlock.KidRules
import com.dewijones92.totum.mobiledata.holdingBack
import com.dewijones92.totum.targets.asTimerState
import com.dewijones92.totum.video.LiveTag
import com.dewijones92.totum.video.liveTagOf
import com.dewijones92.totum.video.videoIdOf
import com.dewijones92.totum.workapps.WorkAppsQuiet
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.Instant

private const val QUIET_RECHECK_MAX_MS = 5 * 60_000L
private const val QUIET_RECHECK_MIN_MS = 1_000L

internal fun effectiveRepeatFor(c: AppContainer): Flow<RepeatMode> = combine(
    c.kidLock.playsForKids,
    c.playbackQueue.state.map { it.current?.group?.id }.distinctUntilChanged(),
    c.appPreferences.settings.map { it.repeatMode }.distinctUntilChanged(),
) { locked, group, chosen -> KidRules.repeat(locked, group, chosen) }

internal fun selectedTargetSleeping(selected: String?, states: List<TargetState>): Boolean =
    selected != null && states.firstOrNull { it.target.id == selected }?.sleep.asTimerState() != SleepTimerState.Off

internal fun activeModesFor(c: AppContainer): Flow<List<ActiveMode>> {
    val first = combine(
        effectiveRepeatFor(c),
        c.exploreMode.on,
        c.kidLock.playsForKids,
        c.playbackController.state.map { it?.speed }.distinctUntilChanged(),
        quietHoursNow(c.workApps, c.playbackController.state.playingItem()),
    ) { chosen, explore, kidLocked, speed, quiet ->
        ModeInputs(chosen, explore, kidLocked, speed, quiet)
    }
    val sleeping = combine(
        c.sleepTimer.state.map { it != SleepTimerState.Off },
        c.targets.selected,
        c.targets.targets,
    ) { phone, selected, states -> phone || selectedTargetSleeping(selected, states) }.distinctUntilChanged()
    val limited = combine(
        c.mobileData.state,
        c.appPreferences.settings.map { it.dataLimitMb }.distinctUntilChanged(),
    ) { used, limitMb -> used.holdingBack(limitMb) }.distinctUntilChanged()
    val timing = c.clock.view.map { memory -> memory.timers.any { it.running } }.distinctUntilChanged()
    return combine(first, sleeping, limited, timing) { inputs, asleep, overLimit, timer ->
        inputs.copy(sleepTimer = asleep, dataLimit = overLimit, timer = timer)
    }
        .map(::activeModesOf)
        .distinctUntilChanged()
}

internal fun playingLive(c: AppContainer): Flow<PlayingLive> = combine(
    c.playbackController.state.map { state -> state?.let { it.itemId to it.contentKind } }.distinctUntilChanged(),
    c.liveStates.states,
) { playing, states ->
    playing?.let { (id, kind) -> liveTagOf(kind, videoIdOf(id)?.let(states::get)) }
}.map { tag ->
    when (tag) {
        LiveTag.Live -> PlayingLive.LIVE
        LiveTag.WasLive -> PlayingLive.WAS_LIVE
        is LiveTag.StartsSoon, null -> PlayingLive.NO
    }
}.distinctUntilChanged()

internal fun startActiveModes(c: AppContainer) {
    c.applicationScope.launch {
        var before: List<ActiveMode>? = null
        c.activeModes.collect { modes ->
            Diag.log(
                "modes",
                "dewidebug active modes ${before?.describe() ?: "(first reading)"} -> ${modes.describe()}"
            )
            before = modes
        }
    }
}

internal fun quietHoursNow(
    workApps: WorkAppsQuiet,
    playing: Flow<MediaItemId?>,
    now: () -> Instant = Instant::now,
): Flow<Boolean> =
    combine(workApps.settings, playing) { _, _ -> }.flatMapLatest {
        flow {
            while (true) {
                val status = workApps.status()
                emit(status is WorkAppsStatus.Groups && status.anyQuiet)
                val untilChange = status?.refreshAt?.let { Duration.between(now(), it).toMillis() }
                delay((untilChange ?: QUIET_RECHECK_MAX_MS).coerceIn(QUIET_RECHECK_MIN_MS, QUIET_RECHECK_MAX_MS))
            }
        }
    }.distinctUntilChanged()
