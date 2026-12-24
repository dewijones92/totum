package com.dewijones92.totum.database

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.dewijones92.totum.domain.MediaItem
import kotlinx.coroutines.flow.Flow

/** A recently-played item (denormalized, same columns as a playlist item + when it was played). */
@Entity(tableName = "play_history")
public data class PlayHistoryEntity(
    @PrimaryKey override val itemId: String,
    public val lastPlayedAtEpochMs: Long,
    override val title: String,
    override val author: String?,
    override val publisher: String? = null,
    override val thumbnailUrl: String?,
    override val sourceId: String,
    override val contentKind: String,
    override val playbackType: String,
    override val handle: String?,
    override val mediaUrl: String?,
    override val viewsText: String? = null,
    override val publishedText: String? = null,
    override val publishedAtEpochMs: Long? = null,
    override val durationMs: Long? = null,
    override val sourceUrl: String? = null,
    override val membersOnly: Boolean = false,
    override val albumId: String? = null,
    override val albumTitle: String? = null,
    public val playedOnId: String? = null,
    public val playedOnLabel: String? = null,
) : PlaylistItemColumns

@Dao
public interface PlayHistoryDao {

    @Query("SELECT * FROM play_history ORDER BY lastPlayedAtEpochMs DESC LIMIT :limit")
    public fun observe(limit: Int): Flow<List<PlayHistoryEntity>>

    @Query("SELECT * FROM play_history ORDER BY lastPlayedAtEpochMs DESC")
    public suspend fun all(): List<PlayHistoryEntity>

    @Query("SELECT lastPlayedAtEpochMs FROM play_history WHERE itemId = :itemId")
    public suspend fun playedAt(itemId: String): Long?

    @Query("SELECT MIN(lastPlayedAtEpochMs) FROM play_history")
    public suspend fun oldestPlayedAt(): Long?

    @Upsert
    public suspend fun upsert(entity: PlayHistoryEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public suspend fun insertIfAbsent(entity: PlayHistoryEntity)

    @Update
    public suspend fun update(entity: PlayHistoryEntity)

    @Transaction
    public suspend fun learnFacts(resolved: MediaItem) {
        all().find { it.itemId == resolved.id.value }?.learning(resolved)?.let { update(it) }
    }

    /** Drops all but the [limit] most-recent, so history stays bounded. */
    @Query(
        "DELETE FROM play_history WHERE itemId NOT IN " +
            "(SELECT itemId FROM play_history ORDER BY lastPlayedAtEpochMs DESC LIMIT :limit)",
    )
    public suspend fun trim(limit: Int)

    @Query("DELETE FROM play_history")
    public suspend fun clear()
}
