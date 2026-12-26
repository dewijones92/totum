package com.dewijones92.totum.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.room.Upsert
import com.dewijones92.totum.domain.MediaItem
import kotlinx.coroutines.flow.Flow

@Dao
@Suppress("TooManyFunctions")
public interface LocalPlaylistDao {

    @Query(
        "SELECT p.id AS id, p.name AS name, p.createdAtEpochMs AS createdAtEpochMs, " +
            "(SELECT COUNT(*) FROM local_playlist_items i WHERE i.playlistId = p.id) AS itemCount " +
            "FROM local_playlists p ORDER BY p.createdAtEpochMs DESC, p.rowid DESC",
    )
    public fun observePlaylists(): Flow<List<PlaylistCountRow>>

    @Query(
        "SELECT p.id AS id, p.name AS name, p.createdAtEpochMs AS createdAtEpochMs, " +
            "(SELECT COUNT(*) FROM local_playlist_items i WHERE i.playlistId = p.id) AS itemCount " +
            "FROM local_playlists p ORDER BY p.createdAtEpochMs DESC, p.rowid DESC",
    )
    public suspend fun playlists(): List<PlaylistCountRow>

    @Query("SELECT * FROM local_playlists WHERE id = :id")
    public suspend fun playlist(id: String): LocalPlaylistEntity?

    @Query("SELECT * FROM local_playlist_items WHERE playlistId = :id ORDER BY position")
    public suspend fun items(id: String): List<LocalPlaylistItemEntity>

    @Query("SELECT * FROM local_playlist_items WHERE playlistId = :id ORDER BY position")
    public fun observeItems(id: String): Flow<List<LocalPlaylistItemEntity>>

    @Query(
        "SELECT playlistId, itemId, playbackType, mediaUrl IS NOT NULL AS hasMediaUrl " +
            "FROM local_playlist_items ORDER BY playlistId, position",
    )
    public fun observeMembers(): Flow<List<PlaylistMemberRow>>

    @Upsert
    public suspend fun upsertPlaylist(playlist: LocalPlaylistEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public suspend fun insertPlaylistIfAbsent(playlist: LocalPlaylistEntity)

    @Query("UPDATE local_playlists SET name = :name WHERE id = :id")
    public suspend fun rename(id: String, name: String)

    @Query("DELETE FROM local_playlists WHERE id = :id")
    public suspend fun deletePlaylist(id: String)

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM local_playlist_items WHERE playlistId = :id")
    public suspend fun nextPosition(id: String): Long

    @Query("SELECT position FROM local_playlist_items WHERE playlistId = :id ORDER BY position")
    public suspend fun positions(id: String): List<Long>

    @Query("SELECT COUNT(*) FROM local_playlist_items WHERE playlistId = :id AND itemId = :itemId")
    public suspend fun countOf(id: String, itemId: String): Int

    @Query("UPDATE local_playlist_items SET position = position + 1 WHERE playlistId = :id AND position >= :from")
    public suspend fun shiftFrom(id: String, from: Long)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    public suspend fun insertItem(item: LocalPlaylistItemEntity): Long

    @Query("DELETE FROM local_playlist_items WHERE playlistId = :playlistId AND itemId = :itemId")
    public suspend fun deleteItem(playlistId: String, itemId: String)

    @Query("UPDATE local_playlist_items SET position = :position WHERE playlistId = :id AND itemId = :itemId")
    public suspend fun place(id: String, itemId: String, position: Long)

    @Query("SELECT * FROM local_playlist_items WHERE playlistId = :id AND itemId IN (:itemIds) ORDER BY position")
    public suspend fun itemsOf(id: String, itemIds: List<String>): List<LocalPlaylistItemEntity>

    @Query("SELECT * FROM local_playlist_items WHERE itemId = :itemId")
    public suspend fun rowsOf(itemId: String): List<LocalPlaylistItemEntity>

    @Update
    public suspend fun updateItem(item: LocalPlaylistItemEntity)

    @Transaction
    public suspend fun learnFacts(resolved: MediaItem) {
        rowsOf(resolved.id.value).forEach { row -> row.learning(resolved)?.let { updateItem(it) } }
    }
}
