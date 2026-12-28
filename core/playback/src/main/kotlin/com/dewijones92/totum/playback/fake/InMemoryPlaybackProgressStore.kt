package com.dewijones92.totum.playback.fake

import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.Chosen
import com.dewijones92.totum.playback.PlaybackProgressStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory [PlaybackProgressStore] for tests and previews.
 *
 * Records exactly what it is told, with none of the Room store's rules (ignore trivial
 * positions, treat near-the-end as finished). Anything asserting those rules belongs in
 * the instrumented test of the real store; anything asserting a *caller's* behaviour
 * wants this, where what goes in is what comes out.
 */
public class InMemoryPlaybackProgressStore(
    private val now: () -> Long = System::currentTimeMillis,
) : PlaybackProgressStore {

    private val states = MutableStateFlow<Map<MediaItemId, PlayState>>(emptyMap())
    private val times = MutableStateFlow<Map<MediaItemId, Long>>(emptyMap())

    override suspend fun lastSavedAtEpochMs(itemId: MediaItemId): Long? = times.value[itemId]

    override suspend fun savedTimes(): Map<MediaItemId, Long> = times.value

    override suspend fun resumePositionMs(itemId: MediaItemId): Long? =
        (playState(itemId) as? PlayState.InProgress)?.positionMs

    override suspend fun playState(itemId: MediaItemId): PlayState = states.value[itemId] ?: PlayState.Unplayed

    override suspend fun durationMs(itemId: MediaItemId): Long? =
        (states.value[itemId] as? PlayState.InProgress)?.durationMs

    override suspend fun save(itemId: MediaItemId, positionMs: Long, durationMs: Long?, chosen: Chosen) {
        // [Chosen.AS_A_RECORD] is a PORT rule ("completion is left exactly as it is"), not one of
        // the Room store's own, so a double that ignored it could not catch a caller passing it
        // wrongly. The floor and the near-the-end rule stay absent, which is the point of this one.
        if (chosen == Chosen.AS_A_RECORD && states.value[itemId] is PlayState.Played) return
        keep(itemId, PlayState.InProgress(positionMs, durationMs), now())
    }

    override fun observeStates(): Flow<Map<MediaItemId, PlayState>> = states

    override suspend fun setPlayed(itemId: MediaItemId, played: Boolean) {
        keep(itemId, if (played) PlayState.Played else PlayState.Unplayed, now())
    }

    override suspend fun restore(itemId: MediaItemId, state: PlayState, savedAtEpochMs: Long): Boolean {
        if ((times.value[itemId] ?: Long.MIN_VALUE) > savedAtEpochMs) return false
        keep(itemId, state, minOf(savedAtEpochMs, now()))
        return true
    }

    private fun keep(itemId: MediaItemId, state: PlayState, at: Long) {
        val gone = state == PlayState.Unplayed
        states.update { if (gone) it - itemId else it + (itemId to state) }
        times.update { if (gone) it - itemId else it + (itemId to at) }
    }
}
