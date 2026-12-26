package com.dewijones92.totum.data.playlist

import com.dewijones92.totum.domain.CollectionMember
import com.dewijones92.totum.domain.LocalPlaylist
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.coroutines.flow.Flow

/**
 * Stores user-curated local playlists (both pillars). One seam; the Room-backed
 * implementation denormalizes each item so a playlist survives offline and stream
 * expiry.
 */
@Suppress("TooManyFunctions")
public interface LocalPlaylistStore {

    /** All playlists, most-recently-created first, with their item counts. */
    public fun observePlaylists(): Flow<List<LocalPlaylist>>

    /** The items of one playlist, in order. */
    public fun observeItems(id: PlaylistId): Flow<List<PlayableItem>>

    public fun observeMembers(): Flow<Map<PlaylistId, List<CollectionMember>>>

    /** Creates an empty playlist, returning its id. */
    public suspend fun create(name: String): PlaylistId

    public suspend fun ensure(id: PlaylistId, name: String)

    public suspend fun rename(id: PlaylistId, name: String)

    public suspend fun delete(id: PlaylistId): RemovedPlaylist?

    public suspend fun restore(removed: RemovedPlaylist)

    /** Appends [item] to the end of the playlist (idempotent per item id); true when it was not there before. */
    public suspend fun addItem(id: PlaylistId, item: PlayableItem): Boolean

    /** Puts [item] at index [at] (clamped to the list), pushing what is there and after it down; no-op if present. */
    public suspend fun insertItem(id: PlaylistId, item: PlayableItem, at: Int)

    public suspend fun removeItem(id: PlaylistId, itemId: com.dewijones92.totum.domain.MediaItemId)

    public suspend fun learnFacts(resolved: MediaItem)

    /** Playlists another device made and nobody has touched here: they are no sign that this device is in use. */
    public suspend fun cameFromElsewhere(): Set<PlaylistId> = emptySet()

    /** Runs [restore], whose writes come from a backup and are therefore old. */
    public suspend fun <T> fromABackup(restore: suspend () -> T): T = restore()
}

public data class RemovedPlaylist(
    public val id: PlaylistId,
    public val name: String,
    public val createdAtEpochMs: Long,
    public val items: List<PlayableItem>,
)
