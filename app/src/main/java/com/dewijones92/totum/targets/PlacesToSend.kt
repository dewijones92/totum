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
        val states = shown().ifEmpty { places?.store?.savedPlaces().orEmpty().mapValues { it.value.state } }
        return items.filter { it.keepsItsPlace && !hasItsOwnStart(it.item.id) }.mapNotNull { playable ->
            val id = playable.item.id
            val at = if (id == starting?.id) starting.positionMs else laterPlaceOf(id, states[id])
            at?.takeIf { it >= WORTH_SENDING_MS }?.let { id.value to it }
        }.toMap()
    }

    private suspend fun laterPlaceOf(id: MediaItemId, state: PlayState?): Long? =
        places?.whereADeviceStarts(id.value) ?: (state as? PlayState.InProgress)
            ?.takeUnless { isNearlyFinished(it.positionMs, it.durationMs ?: 0) }?.positionMs

    private companion object {
        const val WORTH_SENDING_MS = 5_000L
    }
}
