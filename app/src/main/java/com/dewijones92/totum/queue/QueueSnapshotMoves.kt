package com.dewijones92.totum.queue

import com.dewijones92.totum.data.queue.movingAll
import com.dewijones92.totum.data.queue.removingAll
import com.dewijones92.totum.domain.MediaItemId

fun PlaybackQueue.removeAll(ids: Set<MediaItemId>) = reorder("remove x${ids.size}") { it.removingAll(ids) }

fun PlaybackQueue.moveAll(ids: List<MediaItemId>, toTop: Boolean) =
    reorder("move x${ids.size} to the ${if (toTop) "top" else "bottom"}") { it.movingAll(ids, toTop) }
