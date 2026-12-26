package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.data.playlist.LocalPlaylistStore
import com.dewijones92.totum.domain.LocalPlaylist
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.coroutines.flow.first
import java.util.UUID

/** Writes down what a person did here, for the Pi. Every call is made inside [PlaylistNotes.together]. */
internal class PlaylistScribe(
    private val store: LocalPlaylistStore,
    private val notes: PlaylistNotes,
    private val device: () -> String,
    private val leftOut: Set<PlaylistId>,
    private val newMark: () -> String = { UUID.randomUUID().toString().filter(Char::isLetterOrDigit).take(MARK_CHARS) },
) {
    fun shares(id: PlaylistId): Boolean = id !in leftOut

    suspend fun made(id: PlaylistId, name: String, createdAtMs: Long, fromBackup: Boolean = false) {
        val links = notes.links()
        val names = store.observePlaylists().first().associate { it.id.value to it.name }
        val before = links.firstOrNull { it.list == id.value }
        val shared = before?.shared ?: id.value
        val apart = links.filter { it.list != id.value && PlaylistPen.sameName(names[it.list].orEmpty(), name) }
        val mark = newMark()
        notes.link(ListLink(id.value, shared, before?.marks.orEmpty() + mark))
        queue(
            PlaylistChange(
                Does.MAKE,
                shared,
                mark = mark,
                name = name,
                createdAtMs = createdAtMs,
                apart = apart.map { it.shared },
                fromBackup = fromBackup,
            ),
        )
    }

    suspend fun added(id: PlaylistId, item: PlayableItem, after: String? = null, fromBackup: Boolean = false) {
        val link = linkOf(id) ?: return
        val change = adding(link, store.nameOf(id), item, fromBackup) ?: return
        notes.queue(listOf(change.copy(change = change.change.copy(after = after))))
    }

    /** Null when no other device could use the item, so that it stays here alone. */
    private suspend fun adding(link: ListLink, name: String?, item: PlayableItem, fromBackup: Boolean): NewChange? {
        val form = item.sharedForm() ?: return null
        val change = PlaylistChange(
            Does.ADD,
            link.shared,
            key = form.key,
            mark = newMark(),
            name = name,
            fromBackup = fromBackup,
            onlyOn = if (form.isAFileHere) device() else onlyOn(form.key),
        )
        return NewChange(change, item.item.id.value)
    }

    private suspend fun onlyOn(key: String): String? =
        if (HOME_FILE in key) notes.observeOnlyOn().first().entries.firstOrNull { it.key.value == key }?.value else null

    suspend fun removed(id: PlaylistId, itemId: String) {
        val link = linkOf(id) ?: return
        val held = notes.heldAs(id.value, itemId)
        val mine = notes.waitingIn(link.shared).filter { it.change.does == Does.ADD && it.itemId == itemId }
        val key = held?.key ?: mine.firstOrNull()?.change?.key ?: return
        val saw = held?.marks.orEmpty() + mine.mapNotNull { it.change.mark }
        notes.drop(id.value, listOf(key))
        queue(PlaylistChange(Does.REMOVE, link.shared, key = key, saw = saw))
    }

    suspend fun renamed(id: PlaylistId, name: String) {
        val link = linkOf(id) ?: return
        queue(PlaylistChange(Does.RENAME, link.shared, name = name))
    }

    suspend fun deleted(id: PlaylistId) {
        val link = linkOf(id) ?: return
        val mine = notes.waitingIn(link.shared).mapNotNull { it.change.mark }
        val saw = link.marks + notes.held(id.value).flatMap { it.marks } + mine
        notes.unlink(id.value)
        queue(PlaylistChange(Does.DELETE, link.shared, saw = saw.distinct(), by = device()))
    }

    suspend fun broughtBack(shared: String) {
        queue(PlaylistChange(Does.BRING_BACK, shared, mark = newMark()))
    }

    /** A first join, and a join with a Pi that went back: all there is here is said, and nothing is said to be gone. */
    suspend fun everything(fromBackup: Set<String>): Int {
        val lists = store.observePlaylists().first().filter { shares(it.id) }
        return lists.sumOf { list -> wholeList(list, fromBackup) }
    }

    private suspend fun wholeList(list: LocalPlaylist, fromBackup: Set<String>): Int {
        notes.drop(list.id.value, notes.held(list.id.value).map { it.key })
        made(list.id, list.name, list.createdAtEpochMs, restoredMark(list.id, null) in fromBackup)
        val link = checkNotNull(linkOf(list.id))
        val waits = notes.waitingIn(link.shared).filter { it.change.does == Does.ADD }.mapTo(HashSet()) { it.itemId }
        val adds = store.observeItems(list.id).first().filter { it.item.id.value !in waits }
            .mapNotNull { adding(link, list.name, it, fromBackup = restoredMark(list.id, it) in fromBackup) }
        notes.queue(adds)
        return adds.size
    }

    private suspend fun queue(change: PlaylistChange) = notes.queue(listOf(NewChange(change)))

    suspend fun linkOf(id: PlaylistId): ListLink? =
        if (shares(id)) notes.links().firstOrNull { it.list == id.value } else null

    internal companion object {
        private const val MARK_CHARS = 10
        private const val HOME_FILE = "home-file:"

        fun restoredMark(id: PlaylistId, item: PlayableItem?): String = "${id.value} ${item?.item?.id?.value.orEmpty()}"
    }
}

internal suspend fun LocalPlaylistStore.nameOf(id: PlaylistId): String? =
    observePlaylists().first().firstOrNull { it.id == id }?.name
