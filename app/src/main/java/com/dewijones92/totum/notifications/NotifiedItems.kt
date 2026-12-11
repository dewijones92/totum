package com.dewijones92.totum.notifications

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.download.DownloadManager
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.queue.PlaybackQueue
import kotlinx.coroutines.flow.first

internal suspend fun findNotifiedItems(
    queue: PlaybackQueue,
    downloads: DownloadManager,
    ids: List<MediaItemId>,
): List<MediaItem> {
    val wanted = ids.toSet()
    val found = LinkedHashMap<MediaItemId, MediaItem>()
    queue.nowPlaying.value?.item?.takeIf { it.id in wanted }?.let { found[it.id] = it }
    queue.state.value.entries.forEach { entry ->
        entry.item.item.takeIf { it.id in wanted }?.let { found.putIfAbsent(it.id, it) }
    }
    val fromQueue = found.size
    if (found.size < wanted.size) {
        downloads.observeRecords().first().forEach { record ->
            record.item.item.takeIf { it.id in wanted }?.let { found.putIfAbsent(it.id, it) }
        }
    }
    Diag.log(
        "item-actions",
        "dewidebug found ${found.size} of ${wanted.size} notified item(s): $fromQueue from the queue, " +
            "${found.size - fromQueue} from the downloads",
    )
    return ids.mapNotNull { found[it] }
}
