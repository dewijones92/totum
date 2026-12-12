package com.dewijones92.totum.stats

import android.os.SystemClock
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.network.NetworkHealth
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class PlayStatsRecorder(
    private val controller: PlaybackController,
    private val targets: StateFlow<List<TargetState>>,
    private val health: NetworkHealth,
    log: StatsLog,
    pictures: PlayedPictures,
    private val scope: CoroutineScope,
    wallClockMs: () -> Long = System::currentTimeMillis,
    monotonicMs: () -> Long = SystemClock::elapsedRealtime,
) {
    private val plays = PlayQualityTracker(log::record, pictures::of, wallClockMs, monotonicMs)
    private val weak = LinkWeakTracker(log::record, wallClockMs, monotonicMs)
    private val time = TargetTimeTracker(log::record, wallClockMs, monotonicMs)

    fun start() {
        Diag.log(TAG, "dewidebug play stats recording: plays, weak-link time and TV time (ADR 234)")
        scope.launch {
            controller.state.map { it?.sight() }.distinctUntilChanged().collect(plays::observe)
        }
        scope.launch { health.changes().collect { weak.observe(it.quality) } }
        scope.launch {
            while (isActive) {
                weak.observe(health.now().quality)
                time.observe(playingOnTargets())
                delay(SAMPLE_EVERY_MS)
            }
        }
    }

    internal fun playingOnTargets(): Set<TargetSight> {
        val onPi = targets.value
            .filter { it.playing && it.target.kind in SCREENS }
            .map { TargetSight("pi:${it.target.id}", it.target.label, it.target.kind.name) }
        val castFromPhone = controller.state.value?.castingNow()?.let { TargetSight("cast:$it", it, CAST_KIND) }
        return (onPi + listOfNotNull(castFromPhone)).toSet()
    }

    private fun PlaybackState.castingNow(): String? = castDeviceName.takeIf { onCastDevice && isPlaying }

    private companion object {
        const val TAG = "play-quality"
        const val CAST_KIND = "CAST"
        const val SAMPLE_EVERY_MS = 15_000L
        val SCREENS = setOf(TargetKind.TV, TargetKind.CHROMECAST)
    }
}
