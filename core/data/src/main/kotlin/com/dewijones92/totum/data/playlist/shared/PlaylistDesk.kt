package com.dewijones92.totum.data.playlist.shared

/** The lists of one [SharedPlaylistBook] while a [PlaylistPen] writes in them. */
internal class PlaylistDesk(private val from: SharedPlaylistBook, private val nowMs: Long) {
    val lists = LinkedHashMap(from.lists)
    val deleted = LinkedHashMap(from.deleted)
    val counts = LinkedHashMap<String, Int>()
    var at = from.at
        private set

    /** Each change has a number of its own. */
    fun turnOver() {
        at++
    }

    fun count(what: String) {
        counts.merge(what, 1, Int::plus)
    }

    fun live(id: String): BookList? = lists[id] ?: lists.values.firstOrNull { id in it.aka }

    fun joined(named: Set<String>): Map<String, String> =
        named.mapNotNull { id -> live(id)?.id?.takeIf { it != id }?.let { id to it } }.toMap()

    /** While it was deleted, a device may have joined its own copy of it to another list of that name. */
    fun isItselfAgain(id: String) {
        lists.values.filter { id in it.aka }.forEach { put(it.copy(aka = it.aka - id)) }
    }

    fun remembered(id: String): BookDeleted? = deleted[id] ?: deleted.values.firstOrNull { id in it.list.aka }

    fun wasDeleted(id: String, name: String): Boolean =
        remembered(id) != null || deleted.values.any { sameName(it.list.name, name) }

    fun put(list: BookList) {
        lists[list.id] = list
    }

    fun heardBefore(list: BookList?, id: String, key: String, mark: String): Boolean {
        val held = list?.items?.firstOrNull { it.key == key } ?: list?.gone?.get(key)?.was
            ?: remembered(id)?.list?.items?.firstOrNull { it.key == key }
        return held != null && mark in held.marks
    }

    fun book(done: BookBatch): SharedPlaylistBook {
        val batches = if (done.id.isEmpty()) from.batches else from.batches + done
        return from.copy(
            at = at,
            lists = lists,
            deleted = deleted,
            batches = batches.takeLast(SharedPlaylistBook.BATCHES_REMEMBERED),
        ).forgetting(nowMs)
    }
}

/** The room between two places, so that an item put between them leaves the others where they are. */
internal const val GAP: Long = 1L shl 20

internal fun sameName(one: String, other: String): Boolean = one.trim().equals(other.trim(), ignoreCase = true)

internal fun BookDeleted.asGone(at: Long): Map<String, BookGone> =
    list.gone + list.items.associate { it.key to BookGone(at, atMs, it) }

internal fun BookList.replacing(item: BookItem): BookList =
    copy(items = items.map { if (it.key == item.key) item else it })

internal fun BookList.with(item: BookItem, after: String?, at: Long): BookList {
    val behind = when (after) {
        null -> items.lastIndex
        PlaylistChange.AT_THE_FRONT -> -1
        else -> items.indexOfFirst { it.key == after }.takeIf { it >= 0 } ?: items.lastIndex
    }
    val low = items.getOrNull(behind)?.place
    val high = items.getOrNull(behind + 1)?.place
    val place = when {
        low != null && high != null -> low + (high - low) / 2
        low != null -> low + GAP
        high != null -> high - GAP
        else -> 0L
    }
    val put = items.take(behind + 1) + item.copy(place = place) + items.drop(behind + 1)
    val spread = if (place != low) put else put.mapIndexed { i, one -> one.copy(place = i * GAP, changedAt = at) }
    return copy(items = spread, gone = gone - item.key)
}

/** Removed things are kept whole for [SharedPlaylistBook.KEEP_DAYS] by the Pi's own clock, and then forgotten. */
private fun SharedPlaylistBook.forgetting(nowMs: Long): SharedPlaylistBook {
    fun old(atMs: Long) = nowMs - atMs > SharedPlaylistBook.KEEP_MS
    val oldLists = deleted.values.filter { old(it.atMs) }
    val oldItems = lists.values.flatMap { it.gone.values }.filter { old(it.atMs) }
    if (oldLists.isEmpty() && oldItems.isEmpty()) return this
    return copy(
        deleted = deleted - oldLists.map { it.list.id }.toSet(),
        lists = lists.mapValues { (_, list) -> list.copy(gone = list.gone.filterValues { !old(it.atMs) }) },
        forgottenUpTo = maxOf(forgottenUpTo, oldLists.maxOfOrNull { it.at } ?: 0, oldItems.maxOfOrNull { it.at } ?: 0),
    )
}
