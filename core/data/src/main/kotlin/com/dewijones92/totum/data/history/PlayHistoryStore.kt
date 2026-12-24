package com.dewijones92.totum.data.history

import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.flow.Flow

public data class PlayedOn(val deviceId: String, val label: String)

public data class HistoryEntry(val played: PlayableItem, val on: PlayedOn?)

/**
 * Records recently-played items across both pillars, most-recent first. Reuses
 * [PlayableItem] (a [com.dewijones92.totum.domain.MediaItem] + a stable play
 * handle) so a video keeps its watch URL and a podcast its enclosure — history
 * replays survive stream-URL expiry, and it plays back through the same seam.
 */
public interface PlayHistoryStore {

    /** Recently-played items, most-recent first (capped). */
    public fun observe(): Flow<List<PlayableItem>>

    public fun observePlayedOn(): Flow<Map<String, PlayedOn>>

    /**
     * Records [item] as just-played (moving it to the front if already present). With [atMs], the play is
     * stamped at that time instead of now (see [PlayTimes.stamp]): an entry already newer than it is kept as it is.
     */
    public suspend fun record(item: PlayableItem, on: PlayedOn? = null, atMs: Long? = null)

    public suspend fun clear(): List<HistoryEntry>

    public suspend fun restore(entries: List<HistoryEntry>)

    public suspend fun learnFacts(resolved: MediaItem)
}
