package com.dewijones92.totum.data.playlist.shared

import com.dewijones92.totum.data.playlist.RemovedPlaylist
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.PlaylistId
import kotlinx.serialization.json.JsonObject
import java.util.UUID

internal class TookNews(
    val together: Set<String>,
    val newLists: Set<String>,
    val added: Int,
    val removed: Int,
    /** Left out by the Pi because it must be here, and it is not. */
    val missing: Int,
)

/**
 * Makes this device's playlists what the Pi says, with the changes that still wait here on top. Every call is made
 * inside [PlaylistNotes.together].
 */
internal class PlaylistTaker(
    private val store: OwnPlaylists,
    private val notes: PlaylistNotes,
    private val read: (JsonObject) -> PlayableItem?,
) {
    private var added = 0
    private var removed = 0
    private var missing = 0
    private val together = mutableSetOf<String>()
    private val newLists = mutableSetOf<String>()

    suspend fun take(news: PlaylistNews, asked: List<WaitingChange>): TookNews {
        added = 0
        removed = 0
        missing = 0
        together.clear()
        newLists.clear()
        val before = notes.links().mapTo(HashSet()) { it.shared }
        news.joined.forEach { (named, real) -> joined(named, real) }
        val sent = asked.map { it.copy(change = it.change.copy(list = news.joined[it.change.list] ?: it.change.list)) }
        val unknown = news.notKnown.toSet()
        val taken = sent.filterIndexed { index, _ -> index !in unknown }
        notes.forgetWaiting(taken.map { it.seq })
        val mine = sent.filterIndexed { index, _ -> index !in unknown && index !in news.refused }.addsStillHere()
        holdMine(mine)
        news.refused.mapNotNull(sent::getOrNull).forEach { refused(it) }
        news.onlyThese?.let { onlyThese(it) }
        news.goneLists.forEach { goneList(it) }
        val rowsSent = mine.associate { (it.change.list to it.change.key) to it.itemId }
        news.lists.forEach { takeList(it, rowsSent, known = it.id in before) }
        return TookNews(together.toSet(), newLists.toSet(), added, removed, missing)
    }

    private suspend fun linkTo(shared: String) = notes.links().firstOrNull { it.shared == shared }

    private suspend fun joined(asked: String, real: String) {
        if (asked == real) return
        val mine = linkTo(asked)
        val other = linkTo(real)
        notes.renameWaiting(asked, real)
        if (mine == null) return
        if (other == null) notes.link(mine.copy(shared = real)) else moveInto(mine, other)
        together += real
    }

    /** Made here and heard of from elsewhere before the Pi said that the two are one. */
    private suspend fun moveInto(mine: ListLink, other: ListLink) {
        val from = PlaylistId(mine.list)
        val into = PlaylistId(other.list)
        store.items(from).forEach { store.addItem(into, it) }
        val there = notes.held(other.list).mapTo(HashSet()) { it.key }
        notes.hold(notes.held(mine.list).filter { it.key !in there }.map { it.copy(list = other.list) })
        notes.link(other.copy(marks = (other.marks + mine.marks).distinct()))
        notes.unlink(mine.list)
        store.delete(from)
    }

    /** What the Pi took from here is confirmed at once: it may come back only some pages later. */
    private suspend fun holdMine(mine: List<WaitingChange>) {
        mine.groupBy { it.change.list }.forEach { (shared, adds) ->
            val link = linkTo(shared) ?: return@forEach
            val removedSince = notes.waitingIn(link.shared).filter { it.change.does == Does.REMOVE }
                .mapTo(HashSet()) { it.change.key }
            val held = notes.held(link.list).associateBy { it.key }
            notes.hold(
                adds.filter { it.change.key !in removedSince }.mapNotNull { add ->
                    val key = add.change.key ?: return@mapNotNull null
                    val row = add.itemId ?: return@mapNotNull null
                    val before = held[key]
                    val marks = before?.marks.orEmpty() + listOfNotNull(add.change.mark)
                    HeldItem(link.list, key, before?.row ?: row, marks.distinct(), add.change.onlyOn)
                },
            )
        }
    }

    /** A restore wrote it, and the Pi remembers that somebody removed it since. */
    private suspend fun refused(sent: WaitingChange) {
        val link = linkTo(sent.change.list) ?: return
        val id = PlaylistId(link.list)
        val row = sent.itemId
        if (sent.change.does == Does.ADD && row != null) {
            if (notes.heldAs(link.list, row) == null) removeRow(id, row)
        } else if (sent.change.does == Does.MAKE) {
            notes.unlink(link.list)
            store.delete(id)
            removed++
        }
    }

    private suspend fun removeRow(id: PlaylistId, itemId: String) {
        store.removeItem(id, MediaItemId(itemId))
        removed++
    }

    private suspend fun waitingAdds(shared: String): Map<String?, WaitingChange> =
        notes.waitingIn(shared).filter { it.change.does == Does.ADD }.associateBy { it.change.key }

    private suspend fun onlyThese(left: Map<String, List<String>>) {
        notes.links().forEach { link ->
            val keys = left[link.shared]?.toHashSet() ?: return@forEach goneList(link.shared)
            leave(link, notes.held(link.list).filter { it.key !in keys })
        }
    }

    private suspend fun goneList(shared: String) {
        val link = linkTo(shared) ?: return
        val waits = notes.waitingIn(shared).any { it.change.does == Does.ADD || it.change.does == Does.MAKE }
        if (waits) return leave(link, notes.held(link.list))
        notes.unlink(link.list)
        store.delete(PlaylistId(link.list))
        removed++
    }

    private suspend fun leave(link: ListLink, items: List<HeldItem>) {
        if (items.isEmpty()) return
        val adds = waitingAdds(link.shared)
        items.filter { it.key !in adds }.mapNotNull { it.row }.forEach { removeRow(PlaylistId(link.list), it) }
        notes.drop(link.list, items.map { it.key })
    }

    private suspend fun takeList(news: ListNews, rowsSent: Map<Pair<String, String?>, String?>, known: Boolean) {
        val waits = notes.waitingIn(news.id)
        val link = linkTo(news.id) ?: newList(news, waits) ?: return
        val id = PlaylistId(link.list)
        val markOfMine = waits.filter { it.change.does == Does.MAKE }.mapNotNull { it.change.mark }
        notes.link(link.copy(marks = (news.marks + markOfMine).distinct()))
        if (waits.none { it.change.does == Does.RENAME } && store.nameOf(id) != news.name) store.rename(id, news.name)
        val held = notes.held(link.list).associateBy { it.key }
        leave(link, news.gone.mapNotNull(held::get))
        val last = waits.filter { it.change.key != null }.associateBy { it.change.key }
        val foreign = news.items.filter { last[it.key]?.change?.does != Does.REMOVE }.mapNotNull { item ->
            val row = held[item.key]?.row ?: rowsSent[news.id to item.key] ?: last[item.key]?.itemId
            takeItem(id, item, row, heldUnread = held[item.key]?.itemId == HeldItem.UNREADABLE)
        }
        notes.hold(foreign.map { it.first })
        if (known && foreign.any { it.second }) together += news.id
    }

    private suspend fun newList(news: ListNews, waits: List<WaitingChange>): ListLink? {
        if (waits.any { it.change.does == Does.DELETE }) return null
        // A playlist made here keeps its id when it joins another's, and its old name at the Pi can come back.
        val taken = notes.links().any { it.list == news.id }
        val id = PlaylistId(if (taken) UUID.randomUUID().toString() else news.id)
        if (store.nameOf(id) == null) {
            store.restore(RemovedPlaylist(id, news.name, news.createdAtMs, emptyList()))
            newLists += id.value
            added++
        }
        return ListLink(id.value, news.id)
    }

    /** The item as the Pi confirmed it, and whether it is new here. [row] is what it is called here, if it is here. */
    private suspend fun takeItem(
        id: PlaylistId,
        item: ItemNews,
        row: String?,
        heldUnread: Boolean,
    ): Pair<HeldItem, Boolean>? {
        if (row == null && item.item == null && !heldUnread) {
            missing++
            return null
        }
        val body = if (row == null) item.item?.let(read) else null
        val itemId = row ?: body?.item?.id?.value ?: HeldItem.UNREADABLE
        val isNew = body != null && store.addItem(id, body)
        if (isNew) added++
        if (itemId != HeldItem.UNREADABLE) store.place(id, MediaItemId(itemId), item.place)
        return HeldItem(id.value, item.key, itemId, item.marks, item.onlyOn) to isNew
    }
}

/** The adds that nothing later in the same batch took back: only their rows are here. */
private fun List<WaitingChange>.addsStillHere(): List<WaitingChange> = filterIndexed { index, one ->
    one.change.does == Does.ADD && subList(index + 1, size).none { it.change.takesBack(one.change) }
}

private fun PlaylistChange.takesBack(add: PlaylistChange): Boolean =
    list == add.list && (does == Does.DELETE || (does == Does.REMOVE && key == add.key))
