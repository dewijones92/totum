package com.dewijones92.totum.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
@Suppress("TooManyFunctions")
public interface SharedPlaylistDao {

    @Query("SELECT state FROM shared_playlist_state LIMIT 1")
    public fun observeState(): Flow<String?>

    @Query("SELECT state FROM shared_playlist_state LIMIT 1")
    public suspend fun state(): String?

    @Upsert
    public suspend fun save(state: SharedPlaylistStateEntity)

    @Query("SELECT * FROM shared_playlist_links ORDER BY rowid")
    public suspend fun links(): List<SharedPlaylistLinkEntity>

    @Upsert
    public suspend fun link(link: SharedPlaylistLinkEntity)

    @Query("DELETE FROM shared_playlist_links WHERE list = :list")
    public suspend fun deleteLink(list: String)

    @Query("SELECT * FROM shared_playlist_items WHERE list = :list")
    public suspend fun items(list: String): List<SharedPlaylistItemEntity>

    @Query("SELECT * FROM shared_playlist_items WHERE list = :list AND itemId = :itemId LIMIT 1")
    public suspend fun item(list: String, itemId: String): SharedPlaylistItemEntity?

    @Upsert
    public suspend fun hold(items: List<SharedPlaylistItemEntity>)

    @Query("DELETE FROM shared_playlist_items WHERE list = :list AND itemKey IN (:keys)")
    public suspend fun drop(list: String, keys: List<String>)

    @Query("DELETE FROM shared_playlist_items WHERE list = :list")
    public suspend fun dropAll(list: String)

    @Query("SELECT COUNT(*) FROM shared_playlist_items WHERE itemId = :itemId")
    public suspend fun countHeldAs(itemId: String): Int

    /** A file of this device has a row name of its own, which its shared name is not. */
    @Query(
        "SELECT DISTINCT itemId, onlyOn FROM shared_playlist_items WHERE onlyOn IS NOT NULL AND itemKey = itemId",
    )
    public fun observeOnlyOn(): Flow<List<OnlyOnRow>>

    @Query("SELECT MAX(onlyOn) FROM shared_playlist_items WHERE itemKey = :key AND itemId = :key")
    public suspend fun onlyOn(key: String): String?

    @Insert
    public suspend fun queue(changes: List<SharedPlaylistWaitingEntity>)

    @Query("SELECT * FROM shared_playlist_waiting WHERE seq <= :upToSeq ORDER BY seq LIMIT :limit")
    public suspend fun waiting(limit: Int, upToSeq: Long): List<SharedPlaylistWaitingEntity>

    @Query("SELECT * FROM shared_playlist_waiting WHERE shared = :shared ORDER BY seq")
    public suspend fun waitingIn(shared: String): List<SharedPlaylistWaitingEntity>

    @Query("UPDATE shared_playlist_waiting SET shared = :to WHERE shared = :shared")
    public suspend fun renameWaiting(shared: String, to: String)

    @Query("DELETE FROM shared_playlist_waiting WHERE seq IN (:seqs)")
    public suspend fun forgetWaiting(seqs: List<Long>)

    @Query("SELECT COUNT(*) FROM shared_playlist_waiting")
    public fun observeWaiting(): Flow<Int>

    @Query("SELECT COUNT(*) FROM shared_playlist_waiting")
    public suspend fun countWaiting(): Int

    @Query("DELETE FROM shared_playlist_state")
    public suspend fun clearState()

    @Query("DELETE FROM shared_playlist_links")
    public suspend fun clearLinks()

    @Query("DELETE FROM shared_playlist_items")
    public suspend fun clearItems()

    @Query("DELETE FROM shared_playlist_waiting")
    public suspend fun clearWaiting()
}
