package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.data.jellyfin.isJellyfin
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetEntry
import com.dewijones92.totum.data.targets.TargetKind
import com.dewijones92.totum.data.targets.TargetReporting
import com.dewijones92.totum.data.targets.keepsItsPlace
import com.dewijones92.totum.data.targets.markLabel
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isNearlyFinished

internal class PlaceSight(
    val item: PlayableItem,
    val entry: TargetEntry,
    val positionMs: Long,
    val lengthMs: Long?,
    val live: Boolean,
    val start: ItemStart? = null,
)

internal object DeckPlaces {

    fun keepsItsPlace(sight: PlaceSight): Boolean = !sight.live && !sight.entry.loop && sight.item.keepsItsPlace

    fun reached(target: Target, sight: PlaceSight, finished: Boolean): PlaceReached? {
        if (!keepsItsPlace(sight) || !takesPart(sight)) return null
        val reallyFinished = finished &&
            (target.kind == TargetKind.SPEAKER || isNearlyFinished(sight.positionMs, sight.lengthMs ?: 0))
        return PlaceReached(
            itemId = sight.item.item.id.value,
            label = target.markLabel(),
            positionMs = sight.positionMs,
            durationMs = sight.lengthMs,
            finished = reallyFinished,
            start = sight.start,
        )
    }

    private fun takesPart(sight: PlaceSight): Boolean =
        !sight.item.item.id.isJellyfin &&
            TargetReporting.videoIdToReport(sight.entry, signedIn = true) == null
}
