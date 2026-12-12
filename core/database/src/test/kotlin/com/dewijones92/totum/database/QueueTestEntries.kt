package com.dewijones92.totum.database

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import java.time.Instant

internal fun queueEntry(id: String, title: String = "Queued $id", group: QueueGroup? = null, at: Long? = null) =
    QueueEntry(
        PlayableItem(
            MediaItem(
                id = MediaItemId(id),
                sourceId = SourceId("feed"),
                title = title,
                publishedAt = null,
                duration = null,
                mediaUrl = HttpUrl.of("https://feed.test/$id.mp3"),
            ),
            PlayHandle.Podcast(),
        ),
        group,
        at?.let(Instant::ofEpochMilli),
    )

internal fun queueEntries(size: Int) = (0 until size).map { queueEntry("q$it") }
