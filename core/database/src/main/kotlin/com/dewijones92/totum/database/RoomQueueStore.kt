package com.dewijones92.totum.database

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueGroup
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.data.queue.QueueStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant

private const val NANOS_PER_MS = 1_000_000L

/** [QueueStore] backed by Room, reusing the shared playable-item column mapping. */
public class RoomQueueStore(private val dao: QueueDao) : QueueStore {

    @Volatile
    private var loaded: Boolean = false

    private val writing = Mutex()

    /** The table as this store last left it, ids included; null when it cannot be vouched for. */
    private var onDisk: List<QueueEntity>? = null

    override suspend fun load(): QueueSnapshot {
        val rows = writing.withLock { dao.all().also { onDisk = it } }
        Diag.log(
            "queue",
            "dewidebug queue read under the write lock: ${rows.size} rows, now the copy this store diffs against",
        )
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
        write(snapshot)
    }

    override suspend fun replace(snapshot: QueueSnapshot) {
        Diag.log(
            "queue",
            "dewidebug replacing Room queue: size=${snapshot.entries.size} " +
                "cursor=${snapshot.currentIndex} [loaded=$loaded]",
        )
        write(snapshot)
    }

    private suspend fun write(snapshot: QueueSnapshot) = writing.withLock {
        val wanted = withContext(Dispatchers.Default) { rowsOf(snapshot) }
        val stored = onDisk
        val startedAt = System.nanoTime()
        onDisk = null
        var written = false
        try {
            when (stored) {
                null -> writeWhole(snapshot, wanted, startedAt)
                else -> writeDiff(snapshot, stored, wanted, startedAt)
            }
            written = true
        } finally {
            if (!written) {
                Diag.warn(
                    "queue",
                    "dewidebug queue write did not finish; the next save writes the whole queue " +
                        "[wanted=${wanted.size} rows, was=${stored?.size ?: "unknown"} ${tookMs(startedAt)}]",
                )
            }
        }
    }

    private suspend fun writeWhole(snapshot: QueueSnapshot, wanted: List<QueueEntity>, startedAt: Long) {
        val ids = dao.replaceAll(wanted)
        onDisk = wanted.mapIndexed { index, row -> row.copy(rowId = ids[index]) }
        Diag.log(
            "queue",
            "dewidebug queue written whole: ${wanted.size} rows, cursor=${snapshot.currentIndex} " +
                "[why=this store holds no copy of the table, loaded=$loaded ${tookMs(startedAt)}]",
        )
    }

    private suspend fun writeDiff(
        snapshot: QueueSnapshot,
        stored: List<QueueEntity>,
        wanted: List<QueueEntity>,
        startedAt: Long,
    ) {
        val plan = withContext(Dispatchers.Default) { QueueRowDiff.plan(stored, wanted) }
        val changes = plan.changes
        val ids = if (changes.written == 0) emptyList() else dao.applyChanges(changes)
        onDisk = plan.afterwards(ids)
        Diag.log(
            "queue",
            "dewidebug queue written as a diff: ${wanted.size} rows, cursor=${snapshot.currentIndex}, " +
                "inserted=${changes.inserts.size} updated=${changes.updates.size} " +
                "moved=${changes.moves.size} deleted=${changes.deletes.size} " +
                "unchanged=${changes.unchanged} written=${changes.written} " +
                "[positions: ${plan.positionsKept} kept, ${plan.positionsGivenNew} given a new one, " +
                "queue respaced=${plan.respacedBecause ?: "no"}; was=${stored.size} rows ${tookMs(startedAt)}]",
        )
    }

    private fun tookMs(startedAt: Long) = "took=${(System.nanoTime() - startedAt) / NANOS_PER_MS}ms"

    private fun rowsOf(snapshot: QueueSnapshot): List<QueueEntity> =
        snapshot.entries.mapIndexed { index, entry ->
            val (type, handle) = entry.item.handle.typeAndHandle()
            val media = entry.item.item
            QueueEntity(
                position = index * QueuePositions.STRIDE,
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
