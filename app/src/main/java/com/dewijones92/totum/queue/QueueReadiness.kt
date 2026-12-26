package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.OfflineReadiness
import com.dewijones92.totum.domain.asMember

internal fun queueReadiness(
    entries: List<QueueEntry>,
    downloads: Map<MediaItemId, DownloadState>,
    fetchesAutomatically: (QueueEntry) -> Boolean,
): OfflineReadiness {
    val firstEntry = LinkedHashMap<MediaItemId, QueueEntry>()
    entries.forEach { firstEntry.putIfAbsent(it.item.item.id, it) }
    return OfflineReadiness.of(
        entries.map { it.item.item.id },
        stateOf = { downloads[it] ?: DownloadState.NotDownloaded },
        fetchedAutomatically = { id -> firstEntry[id]?.let(fetchesAutomatically) ?: true },
        fetchable = { id -> firstEntry[id]?.item?.asMember?.fetchable ?: true },
    )
}
