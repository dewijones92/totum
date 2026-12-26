package com.dewijones92.totum.database

import androidx.room.withTransaction
import com.dewijones92.totum.data.playlist.shared.HeldItem
import com.dewijones92.totum.data.playlist.shared.ListLink
import com.dewijones92.totum.data.playlist.shared.NewChange
import com.dewijones92.totum.data.playlist.shared.PlaylistChange
import com.dewijones92.totum.data.playlist.shared.PlaylistNotes
import com.dewijones92.totum.data.playlist.shared.SharedPlaylistJson
import com.dewijones92.totum.data.playlist.shared.SharingState
import com.dewijones92.totum.data.playlist.shared.WaitingChange
import com.dewijones92.totum.domain.MediaItemId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** [PlaylistNotes] in the playlists' own database, so that [together] is one transaction over both. */
@Suppress("TooManyFunctions")
public class RoomPlaylistNotes(private val database: TotumDatabase) : PlaylistNotes {

    private val dao = database.sharedPlaylistDao()

    override suspend fun <T> together(work: suspend () -> T): T = database.withTransaction { work() }

    override fun observeState(): Flow<SharingState> = dao.observeState().distinctUntilChanged().map(::stateFrom)

    override suspend fun state(): SharingState = stateFrom(dao.state())

    private fun stateFrom(text: String?): SharingState =
        text?.let { SharedPlaylistJson.decodeFromString(SharingState.serializer(), it) } ?: SharingState()

    override suspend fun save(state: SharingState): Unit = dao.save(
        SharedPlaylistStateEntity(ONLY_ROW, SharedPlaylistJson.encodeToString(SharingState.serializer(), state)),
    )

    override suspend fun links(): List<ListLink> = dao.links().map { ListLink(it.list, it.shared, it.marks.marks()) }

    override suspend fun link(link: ListLink): Unit =
        dao.link(SharedPlaylistLinkEntity(link.list, link.shared, link.marks.joinToString(" ")))

    override suspend fun unlink(list: String) {
        dao.deleteLink(list)
        dao.dropAll(list)
    }

    override suspend fun held(list: String): List<HeldItem> = dao.items(list).map { it.toHeld() }

    override suspend fun heldAs(list: String, itemId: String): HeldItem? = dao.item(list, itemId)?.toHeld()

    private fun SharedPlaylistItemEntity.toHeld() = HeldItem(list, itemKey, itemId, marks.marks(), onlyOn)

    override suspend fun hold(items: List<HeldItem>): Unit = dao.hold(
        items.map { SharedPlaylistItemEntity(it.list, it.key, it.itemId, it.marks.joinToString(" "), it.onlyOn) },
    )

    override suspend fun countUnreadable(): Int = dao.countHeldAs(HeldItem.UNREADABLE)

    override suspend fun drop(list: String, keys: Collection<String>): Unit =
        keys.chunked(NAMES_A_QUERY).forEach { dao.drop(list, it) }

    override fun observeOnlyOn(): Flow<Map<MediaItemId, String>> = dao.observeOnlyOn().distinctUntilChanged()
        .map { rows -> rows.associate { MediaItemId(it.itemId) to it.onlyOn } }

    override suspend fun onlyOn(key: String): String? = dao.onlyOn(key)

    override suspend fun queue(changes: List<NewChange>): Unit = dao.queue(
        changes.map { new ->
            val body = SharedPlaylistJson.encodeToString(PlaylistChange.serializer(), new.change)
            SharedPlaylistWaitingEntity(seq = 0, new.change.list, new.itemId, body)
        },
    )

    override suspend fun waiting(limit: Int, upToSeq: Long): List<WaitingChange> =
        dao.waiting(limit, upToSeq).map { it.toWaiting() }

    override suspend fun waitingIn(shared: String): List<WaitingChange> = dao.waitingIn(shared).map { it.toWaiting() }

    private fun SharedPlaylistWaitingEntity.toWaiting() = WaitingChange(
        seq,
        SharedPlaylistJson.decodeFromString(PlaylistChange.serializer(), change).copy(list = shared),
        itemId,
    )

    override suspend fun renameWaiting(shared: String, to: String): Unit = dao.renameWaiting(shared, to)

    override suspend fun forgetWaiting(seqs: List<Long>): Unit =
        seqs.chunked(NAMES_A_QUERY).forEach { dao.forgetWaiting(it) }

    override fun observeWaiting(): Flow<Int> = dao.observeWaiting().distinctUntilChanged()

    override suspend fun countWaiting(): Int = dao.countWaiting()

    override suspend fun clear() {
        dao.clearState()
        dao.clearLinks()
        dao.clearItems()
        dao.clearWaiting()
    }

    private fun String.marks(): List<String> = split(' ').filter { it.isNotEmpty() }

    private companion object {
        const val ONLY_ROW = 1
        const val NAMES_A_QUERY = 500
    }
}
