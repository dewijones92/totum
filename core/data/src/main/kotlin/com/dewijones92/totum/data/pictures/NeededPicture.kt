package com.dewijones92.totum.data.pictures

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.SourceId
import com.dewijones92.totum.domain.isOnThisPhone
import com.dewijones92.totum.domain.withArtworkFrom

public data class NeededPicture(val url: String?, val queuePlace: Int?, val downloadedAtMs: Long?)

public fun neededPictures(
    downloaded: List<DownloadedMedia>,
    queue: QueueSnapshot,
    sourceArtwork: Map<SourceId, HttpUrl>,
): List<NeededPicture> {
    val fromHere = queue.entries.subList(queue.place.coerceIn(0, queue.entries.size), queue.entries.size)
    val queued = HashMap<MediaItemId, IndexedValue<MediaItem>>()
    fromHere.forEachIndexed { place, entry ->
        queued.putIfAbsent(entry.item.item.id, IndexedValue(place, entry.item.item))
    }
    return downloaded.filterNot { it.item.isOnThisPhone }.map { media ->
        val inQueue = queued[media.item.id]
        val url = media.item.thumbnailUrl
            ?: inQueue?.value?.thumbnailUrl
            ?: media.item.withArtworkFrom(sourceArtwork).thumbnailUrl
        NeededPicture(url?.value, inQueue?.index, media.downloadedAt?.toEpochMilli())
    }
}
