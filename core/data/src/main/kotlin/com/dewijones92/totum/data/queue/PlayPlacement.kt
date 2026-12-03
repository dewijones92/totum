package com.dewijones92.totum.data.queue

import com.dewijones92.totum.data.targets.QueueMode
import com.dewijones92.totum.domain.PlayableItem

public enum class PlayPlacement(public val diagName: String, public val mode: QueueMode) {
    NOW("now", QueueMode.PLAY),
    AFTER_CURRENT("after the playing item", QueueMode.NEXT),
    END("the end of the queue", QueueMode.END),
    ;

    public fun startsRun(somethingPlaying: Boolean): Boolean = this == NOW || !somethingPlaying
    public companion object {
        public val DEFAULT: PlayPlacement = NOW

        public fun somethingLoaded(hasCurrentItem: Boolean, currentEnded: Boolean): Boolean =
            hasCurrentItem && !currentEnded

        public fun loadedReason(hasCurrentItem: Boolean, currentEnded: Boolean): String = when {
            !hasCurrentItem -> "the queue is empty"
            currentEnded -> "the current item has ended"
            else -> "an item is loaded, playing or paused"
        }

        public fun of(mode: QueueMode): PlayPlacement = when (mode) {
            QueueMode.PLAY, QueueMode.REPLACE -> NOW
            QueueMode.NEXT -> AFTER_CURRENT
            QueueMode.END -> END
        }

        public fun fromStored(name: String?): PlayPlacement = entries.firstOrNull { it.name == name } ?: DEFAULT
    }
}

public fun QueueSnapshot.placingRun(
    placement: PlayPlacement,
    items: List<PlayableItem>,
    group: QueueGroup? = null,
): QueueSnapshot = when (placement) {
    PlayPlacement.NOW -> insertingAllAtPlace(items, group)
    PlayPlacement.AFTER_CURRENT -> insertingAllNext(items, group)
    PlayPlacement.END -> appendingAll(items, group)
}
