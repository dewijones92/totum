package com.dewijones92.totum.queue

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.MediaItemId

sealed interface QueueRestored {
    class Now(val size: Int, private val takeBack: () -> Boolean) : QueueRestored {
        fun undo(): Boolean = takeBack()

        override fun toString(): String = "Now(size=$size)"
    }

    data class AfterARestart(val size: Int) : QueueRestored
}

suspend fun PlaybackQueue.restore(entries: List<QueueEntry>): QueueRestored {
    val playing = nowPlaying.value?.item?.id
    val changed = replaceOnceLoaded("restore a backup's queue") { it.replacedBy(entries, playing) }
    if (changed == null) {
        writeForTheNextStart(QueueSnapshot(entries))
        Diag.warn(
            "queue",
            "dewidebug restore: the saved queue was never loaded in this run, so the backup's ${entries.size} " +
                "row(s) went to disk for the next start and the queue on the screen is left as it is",
        )
        return QueueRestored.AfterARestart(entries.size)
    }
    val (before, after) = changed
    Diag.log(
        "queue",
        "dewidebug restore: the queue went from ${before.entries.size} to ${after.entries.size} row(s) " +
            "(${entries.size} in the backup); playing=${playing?.value ?: "nothing"} " +
            "cursor ${before.currentIndex} -> ${after.currentIndex}" +
            if (after.entries.size > entries.size) ", kept as the first row because the backup lacks it" else "",
    )
    return QueueRestored.Now(after.entries.size) { putBackUnlessChanged("restore a backup's queue", before, after) }
}

internal fun QueueSnapshot.replacedBy(restored: List<QueueEntry>, playing: MediaItemId?): QueueSnapshot {
    val rows = QueueSnapshot(restored).deduplicated()
    val at = rows.entries.indexOfFirst { it.item.item.id == playing }
    val own = current?.takeIf { it.item.item.id == playing }
    return when {
        at >= 0 -> rows.copy(currentIndex = at)
        own != null -> QueueSnapshot(listOf(own) + rows.entries, currentIndex = 0)
        else -> rows
    }
}
