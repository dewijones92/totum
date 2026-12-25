package com.dewijones92.totum.targets

import com.dewijones92.totum.data.targets.keepsItsPlace
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isNearlyFinished

class StartingAt(val id: MediaItemId, val positionMs: Long?)

class PlacesToSend(
    private val places: PlacesFromDevices?,
    private val hasItsOwnStart: (MediaItemId) -> Boolean,
    private val shown: () -> Map<MediaItemId, PlayState>,
) {
    suspend fun of(items: List<PlayableItem>, starting: StartingAt?): Map<String, Long> {
        val onThisPhone = places?.store?.savedPlaces().orEmpty().mapValues { it.value.state }
        val states = shown().ifEmpty { onThisPhone }
        return items.filter { it.keepsItsPlace && !hasItsOwnStart(it.item.id) }.mapNotNull { playable ->
            val id = playable.item.id
            val at = if (id == starting?.id) starting.positionMs else laterPlaceOf(id, states[id])
            val place = at?.takeIf { it >= WORTH_SENDING_MS }
                ?: FROM_THE_START.takeIf { places?.book?.startsOver(id.value, onThisPhone[id]) == true }
            place?.let { id.value to it }
        }.toMap()
    }

    private suspend fun laterPlaceOf(id: MediaItemId, state: PlayState?): Long? =
        places?.whereADeviceStarts(id.value) ?: (state as? PlayState.InProgress)
            ?.takeUnless { it.isAtItsEnd() }?.positionMs

    private companion object {
        const val WORTH_SENDING_MS = 5_000L
        const val FROM_THE_START = 0L
    }
}

internal fun PlayState?.isAtItsEnd(): Boolean = when (this) {
    null, PlayState.Unplayed -> false
    PlayState.Played -> true
    is PlayState.InProgress -> isNearlyFinished(positionMs, durationMs ?: 0)
}
