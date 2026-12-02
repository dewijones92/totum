package com.dewijones92.totum.database

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.QueueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Instant

/** [QueueStore] backed by Room, reusing the shared playable-item column mapping. */
public class RoomQueueStore(private val dao: QueueDao) : QueueStore {

    @Volatile
    private var loaded: Boolean = false

    override suspend fun load(): QueueSnapshot {
        val rows = dao.all()
        return withContext(Dispatchers.Default) { snapshotOf(rows) }.also { loaded = true }
    }

    private fun snapshotOf(rows: List<QueueEntity>): QueueSnapshot {
        // A row that can't be rebuilt (an unusable handle) is dropped, so the cursor
        // is derived from what survived rather than from the raw row positions.
        val kept = rows.mapNotNull { row ->
            val item = playlistItemFrom(row) ?: return@mapNotNull null
            val group = row.groupId?.let { QueueGroup(it, row.groupTitle.orEmpty()) }
            QueueEntry(item, group, row.addedAtEpochMs?.let(Instant::ofEpochMilli)) to row.isCurrent
        }
        return QueueSnapshot(
            entries = kept.map { it.first },
            currentIndex = kept.indexOfFirst { it.second },
        )
    }

    override suspend fun save(snapshot: QueueSnapshot) {
        if (!loaded) {
            Diag.warn(
                "queue",
                "dewidebug refused to save queue to Room: size=${snapshot.entries.size} " +
                    "cursor=${snapshot.currentIndex} [loaded=false]",
            )
            return
        }
        dao.replaceAll(withContext(Dispatchers.Default) { rowsOf(snapshot) })
    }

    override suspend fun replace(snapshot: QueueSnapshot) {
        Diag.log(
            "queue",
            "dewidebug replacing Room queue: size=${snapshot.entries.size} " +
                "cursor=${snapshot.currentIndex} [loaded=$loaded]",
        )
        dao.replaceAll(withContext(Dispatchers.Default) { rowsOf(snapshot) })
    }

    private fun rowsOf(snapshot: QueueSnapshot): List<QueueEntity> =
        snapshot.entries.mapIndexed { index, entry ->
            val (type, handle) = entry.item.handle.typeAndHandle()
            val media = entry.item.item
            QueueEntity(
                position = index.toLong(),
                groupId = entry.group?.id,
                groupTitle = entry.group?.title,
                isCurrent = index == snapshot.currentIndex,
                itemId = media.id.value,
                title = media.title,
                author = media.author,
                publisher = media.publisher,
                thumbnailUrl = media.thumbnailUrl?.value,
                sourceId = media.sourceId.value,
                contentKind = media.contentKind.name,
                // The listing's own facts, or they are lost the moment the row is written -- see
                // PlaylistItemColumns.
                viewsText = media.viewsText,
                publishedText = media.publishedText,
                publishedAtEpochMs = media.publishedAt?.toEpochMilli(),
                durationMs = media.duration?.inWholeMilliseconds,
                sourceUrl = media.sourceUrl?.value,
                membersOnly = media.membersOnly,
                albumId = media.album?.id,
                albumTitle = media.album?.title,
                playbackType = type,
                handle = handle,
                mediaUrl = media.mediaUrl?.storedValue(),
                addedAtEpochMs = entry.addedAt?.toEpochMilli(),
            )
        }
}
