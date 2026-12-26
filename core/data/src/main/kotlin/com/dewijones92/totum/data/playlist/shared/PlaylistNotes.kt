package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.domain.LocalPlaylist
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** The device's own playlists as sharing needs them: read once, also in the middle of [PlaylistNotes.together]. */
public interface OwnPlaylists : LocalPlaylistStore {
    public suspend fun lists(): List<LocalPlaylist>

    public suspend fun items(id: PlaylistId): List<PlayableItem>

    public suspend fun itemsOf(id: PlaylistId, itemIds: List<MediaItemId>): List<PlayableItem>

    /** The Pi gives out the numbers by which items stand, so a device need not work an order out. */
    public suspend fun place(id: PlaylistId, itemId: MediaItemId, place: Long)
}

internal suspend fun OwnPlaylists.nameOf(id: PlaylistId): String? = lists().firstOrNull { it.id == id }?.name

public data class ListLink(val list: String, val shared: String, val marks: List<String> = emptyList())

/**
 * An item of [list] that the Pi has confirmed. [itemId] is its row here, [key] what every device calls it. An item this
 * app cannot read has no row and is held as [UNREADABLE], so that a delete here still names its marks.
 */
public data class HeldItem(
    val list: String,
    val key: String,
    val itemId: String,
    val marks: List<String>,
    val onlyOn: String? = null,
) {
    public val row: String? get() = itemId.takeIf { it != UNREADABLE }

    public companion object {
        public const val UNREADABLE: String = ""
    }
}

public data class NewChange(val change: PlaylistChange, val itemId: String? = null)

/** A change that has not reached the Pi, without the item itself: that is read from its row when it is sent. */
public data class WaitingChange(val seq: Long, val change: PlaylistChange, val itemId: String? = null)

@Serializable
public data class SentBatch(val id: String, val lastSeq: Long)

@Serializable
public data class SharingState(
    val joined: Boolean = false,
    val joining: Boolean = false,
    val number: String? = null,
    /** Something was missing in an answer, so the next one is asked for from the start. */
    val fromTheStart: Boolean = false,
    /** How many items this app could not read, and which version of it that was. */
    val unreadable: Int = 0,
    val readBy: String? = null,
    val batch: SentBatch? = null,
    val heardAtMs: Long? = null,
    /** The playlists that became one with another device's in the first join, for the one sentence about it. */
    val together: Set<String> = emptySet(),
    val tellJoined: Int = 0,
    val deleted: List<DeletedPlaylist> = emptyList(),
    /** What a restore wrote here before the first join, as list and key. */
    val fromBackup: Set<String> = emptySet(),
    val cameFromElsewhere: Set<String> = emptySet(),
)

/**
 * What sharing remembers on this device. It lives in the same database as the playlists, and [together] writes both at
 * once: a playlist and what is known of it change together and are lost together.
 */
@Suppress("TooManyFunctions")
public interface PlaylistNotes {
    public suspend fun <T> together(work: suspend () -> T): T

    public fun observeState(): Flow<SharingState>

    public suspend fun state(): SharingState

    public suspend fun save(state: SharingState)

    public suspend fun links(): List<ListLink>

    public suspend fun link(link: ListLink)

    /** Forgets the link and what the Pi confirmed in it. */
    public suspend fun unlink(list: String)

    public suspend fun held(list: String): List<HeldItem>

    public suspend fun heldAs(list: String, itemId: String): HeldItem?

    public suspend fun hold(items: List<HeldItem>)

    public suspend fun countUnreadable(): Int

    public suspend fun drop(list: String, keys: Collection<String>)

    /** The rows whose file is on another device only, and what to call that device. */
    public fun observeOnlyOn(): Flow<Map<MediaItemId, String>>

    public suspend fun onlyOn(key: String): String?

    public suspend fun queue(changes: List<NewChange>)

    public suspend fun waiting(limit: Int, upToSeq: Long = Long.MAX_VALUE): List<WaitingChange>

    public suspend fun waitingIn(shared: String): List<WaitingChange>

    public suspend fun renameWaiting(shared: String, to: String)

    public suspend fun forgetWaiting(seqs: List<Long>)

    public fun observeWaiting(): Flow<Int>

    public suspend fun countWaiting(): Int

    public suspend fun clear()
}
