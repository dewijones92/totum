package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.data.playlist.RemovedPlaylist
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * The device's own playlists, with every change also written down for the other devices once this one has joined them
 * (ADR 296). Reading is the device's own store alone, so nothing shown waits for the Pi.
 */
@Suppress("TooManyFunctions")
public class SharingPlaylistStore internal constructor(
    private val inner: OwnPlaylists,
    private val notes: PlaylistNotes,
    private val scribe: PlaylistScribe,
    private val clock: () -> Long,
    private val syncing: Mutex,
) : LocalPlaylistStore by inner {

    private class Restoring : AbstractCoroutineContextElement(Restoring) {
        val wrote = mutableSetOf<String>()

        companion object : CoroutineContext.Key<Restoring>
    }

    /**
     * What [restore] writes is known to be old: it brings back nothing that a device removed since. It takes turns with
     * the Pi's answers, because one of them can make a playlist that is half restored one with another's.
     */
    override suspend fun <T> fromABackup(restore: suspend () -> T): T = syncing.withLock {
        val restoring = Restoring()
        val done = withContext(restoring) { restore() }
        notes.together {
            val state = notes.state()
            if (!state.joined) notes.save(state.copy(fromBackup = state.fromBackup + restoring.wrote))
        }
        done
    }

    override suspend fun cameFromElsewhere(): Set<PlaylistId> =
        notes.state().cameFromElsewhere.mapTo(HashSet()) { PlaylistId(it) }

    private suspend fun recording(id: PlaylistId, item: PlayableItem? = null, write: suspend (Boolean) -> Unit) {
        val restoring = currentCoroutineContext()[Restoring]
        restoring?.wrote?.add(PlaylistScribe.restoredMark(id, item))
        val state = notes.state()
        if (id.value in state.cameFromElsewhere) {
            notes.save(state.copy(cameFromElsewhere = state.cameFromElsewhere - id.value))
        }
        if (scribe.shares(id) && state.joined) write(restoring != null)
    }

    override suspend fun create(name: String): PlaylistId = notes.together {
        inner.create(name).also { id -> recording(id) { scribe.made(id, name, clock(), fromBackup = it) } }
    }

    override suspend fun ensure(id: PlaylistId, name: String): Unit = notes.together {
        val there = inner.nameOf(id) != null
        inner.ensure(id, name)
        if (!there) recording(id) { scribe.made(id, name, clock(), fromBackup = it) }
    }

    override suspend fun rename(id: PlaylistId, name: String): Unit = notes.together {
        inner.rename(id, name)
        recording(id) { scribe.renamed(id, name) }
    }

    override suspend fun delete(id: PlaylistId): RemovedPlaylist? = notes.together {
        inner.delete(id).also { gone -> if (gone != null) recording(id) { scribe.deleted(id) } }
    }

    override suspend fun restore(removed: RemovedPlaylist): Unit = notes.together {
        val there = inner.nameOf(removed.id) != null
        inner.restore(removed)
        if (!there) {
            recording(removed.id) {
                scribe.made(removed.id, removed.name, removed.createdAtEpochMs)
                removed.items.forEach { item -> scribe.added(removed.id, item) }
            }
        }
    }

    /** Another device can delete a playlist while something here still wants to add to it. */
    private suspend fun isGone(id: PlaylistId): Boolean = (inner.nameOf(id) == null).also { gone ->
        if (gone) Diag.log("playlists", "dewidebug nothing is added to ${id.value}: that playlist is gone")
    }

    override suspend fun addItem(id: PlaylistId, item: PlayableItem): Boolean = notes.together {
        if (isGone(id)) return@together false
        inner.addItem(id, item).also { new ->
            if (new) recording(id, item) { scribe.added(id, item, fromBackup = it) }
        }
    }

    override suspend fun insertItem(id: PlaylistId, item: PlayableItem, at: Int): Unit = notes.together {
        if (isGone(id)) return@together
        val before = inner.items(id)
        inner.insertItem(id, item, at)
        if (before.none { it.item.id == item.item.id }) {
            val after = when {
                at >= before.size -> null
                at <= 0 -> PlaylistChange.AT_THE_FRONT
                else -> before[at - 1].sharedForm()?.key
            }
            recording(id, item) { scribe.added(id, item, after) }
        }
    }

    override suspend fun removeItem(id: PlaylistId, itemId: MediaItemId): Unit = notes.together {
        inner.removeItem(id, itemId)
        recording(id) { scribe.removed(id, itemId.value) }
    }
}
