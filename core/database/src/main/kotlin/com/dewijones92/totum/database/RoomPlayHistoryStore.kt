package com.dewijones92.totum.database

import com.dewijones92.totum.data.history.HistoryEntry
import com.dewijones92.totum.data.history.PlayHistoryStore
import com.dewijones92.totum.data.history.PlayTimes
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayableItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** [PlayHistoryStore] backed by Room; reuses the shared playlist-item column mapping. */
public class RoomPlayHistoryStore(
    private val dao: PlayHistoryDao,
    private val limit: Int = 50,
) : PlayHistoryStore {

    override fun observe(): Flow<List<PlayableItem>> = dao.observe(limit).map { rows ->
        rows.mapNotNull(::playlistItemFrom)
    }

    override fun observePlayedOn(): Flow<Map<String, PlayedOn>> = dao.observe(limit).map { rows ->
        rows.mapNotNull { row -> row.playedOn()?.let { row.itemId to it } }.toMap()
    }

    override suspend fun record(item: PlayableItem, on: PlayedOn?, atMs: Long?) {
        val existing = atMs?.let { dao.playedAt(item.item.id.value) }
        val playedAt = PlayTimes.stamp(item.item.id.value, existing, atMs, System.currentTimeMillis()) ?: return
        dao.upsert(entityOf(item, on, playedAt))
        dao.trim(limit)
    }

    override suspend fun clear(): List<HistoryEntry> {
        val cleared = dao.all().mapNotNull { row -> playlistItemFrom(row)?.let { HistoryEntry(it, row.playedOn()) } }
        dao.clear()
        return cleared
    }

    override suspend fun restore(entries: List<HistoryEntry>) {
        val firstPlayedAt = dao.oldestPlayedAt()?.minus(1) ?: System.currentTimeMillis()
        entries.forEachIndexed { index, entry ->
            dao.insertIfAbsent(entityOf(entry.played, entry.on, firstPlayedAt - index))
        }
        dao.trim(limit)
    }

    override suspend fun learnFacts(resolved: MediaItem): Unit = dao.learnFacts(resolved)
}

internal fun PlayHistoryEntity.learning(resolved: MediaItem): PlayHistoryEntity? =
    playlistItemFrom(this)?.learning(resolved)?.let { entityOf(it, playedOn(), lastPlayedAtEpochMs) }

internal fun PlayHistoryEntity.playedOn(): PlayedOn? {
    val id = playedOnId ?: return null
    val label = playedOnLabel ?: return null
    return PlayedOn(id, label)
}

internal fun entityOf(item: PlayableItem, on: PlayedOn?, playedAt: Long): PlayHistoryEntity {
    val (type, handle) = item.handle.typeAndHandle()
    return PlayHistoryEntity(
        itemId = item.item.id.value,
        lastPlayedAtEpochMs = playedAt,
        title = item.item.title,
        author = item.item.author,
        publisher = item.item.publisher,
        thumbnailUrl = item.item.thumbnailUrl?.value,
        sourceId = item.item.sourceId.value,
        contentKind = item.item.contentKind.name,
        // The listing's own facts, or they are lost the moment the row is written -- see
        // PlaylistItemColumns.
        viewsText = item.item.viewsText,
        publishedText = item.item.publishedText,
        publishedAtEpochMs = item.item.publishedAt?.toEpochMilli(),
        durationMs = item.item.duration?.inWholeMilliseconds,
        sourceUrl = item.item.sourceUrl?.value,
        membersOnly = item.item.membersOnly,
        albumId = item.item.album?.id,
        albumTitle = item.item.album?.title,
        playbackType = type,
        handle = handle,
        mediaUrl = item.item.mediaUrl?.storedValue(),
        playedOnId = on?.deviceId,
        playedOnLabel = on?.label,
    )
}
