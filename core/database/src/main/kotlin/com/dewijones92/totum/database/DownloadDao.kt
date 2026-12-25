package com.dewijones92.totum.database

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.fillingSilenceFrom
import kotlinx.coroutines.flow.Flow

@Dao
public interface DownloadDao {

    /** Emits once when collected and again after every change to the table; the number is not the point. */
    @Query("SELECT COUNT(*) FROM downloads")
    public fun changes(): Flow<Int>

    @Query("SELECT * FROM downloads")
    public suspend fun all(): List<DownloadEntity>

    @Query("SELECT * FROM downloads WHERE itemId = :id")
    public suspend fun get(id: String): DownloadEntity?

    @Upsert
    public suspend fun upsert(entity: DownloadEntity)

    @Transaction
    public suspend fun learnFacts(resolved: MediaItem) {
        val row = get(resolved.id.value) ?: return
        upsert(row.learningFactsFrom(resolved))
    }

    @Transaction
    public suspend fun putKeepingFacts(entity: DownloadEntity) {
        val existing = get(entity.itemId)
        val held = existing?.let(::playlistItemFrom)?.item
        val stillDownloaded = existing != null && entity.isTheSameCopyAs(existing)
        val keepingSegments = entity.copy(
            skipSegments = entity.skipSegments ?: existing?.skipSegments,
            downloadedAtEpochMs = existing?.downloadedAtEpochMs?.takeIf { stillDownloaded }
                ?: entity.downloadedAtEpochMs,
            openedAtEpochMs = entity.openedAtEpochMs ?: existing?.openedAtEpochMs,
        )
        upsert(if (held == null) keepingSegments else keepingSegments.learningFactsFrom(held))
    }

    @Query("UPDATE downloads SET openedAtEpochMs = :at WHERE itemId = :id")
    public suspend fun noteOpened(id: String, at: Long): Int

    @Query("UPDATE downloads SET skipSegments = :segments WHERE itemId = :id")
    public suspend fun setSkipSegments(id: String, segments: String)

    @Query("DELETE FROM downloads WHERE itemId = :id")
    public suspend fun delete(id: String)
}

private fun DownloadEntity.isTheSameCopyAs(other: DownloadEntity): Boolean {
    val height = videoHeight?.takeIf { it > 0 }
    val otherHeight = other.videoHeight?.takeIf { it > 0 }
    return status == other.status && localPath == other.localPath && audioOnly == other.audioOnly &&
        (height == null || otherHeight == null || height == otherHeight)
}

private fun DownloadEntity.learningFactsFrom(resolved: MediaItem): DownloadEntity {
    val item = playlistItemFrom(this)?.item ?: return this
    val filled = item.fillingSilenceFrom(resolved)
    return copy(
        title = filled.title,
        author = filled.author,
        publisher = filled.publisher,
        thumbnailUrl = filled.thumbnailUrl?.value,
        viewsText = filled.viewsText,
        publishedText = filled.publishedText,
        publishedAtEpochMs = filled.publishedAt?.toEpochMilli(),
        durationMs = filled.duration?.inWholeMilliseconds,
        albumId = filled.album?.id,
        albumTitle = filled.album?.title,
        sourceUrl = filled.sourceUrl?.value,
        contentKind = filled.contentKind.name,
    )
}
