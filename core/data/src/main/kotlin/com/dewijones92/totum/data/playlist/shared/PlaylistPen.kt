package com.dewijones92.totum.data.playlist.shared

/** Writes one batch of changes into a [SharedPlaylistBook]. */
internal class PlaylistPen(private val from: SharedPlaylistBook, private val nowMs: Long) {
    private val lists = LinkedHashMap(from.lists)
    private val deleted = LinkedHashMap(from.deleted)
    private var at = from.at
    private val counts = LinkedHashMap<String, Int>()

    private enum class Taken { YES, REFUSED, NOT_KNOWN }

    fun write(ask: PlaylistAsk): BookBatch {
        val taken = ask.changes.map { change ->
            at++
            take(change).also { count(if (it == Taken.YES) change.does else it.name.lowercase()) }
        }
        return BookBatch(
            id = ask.batch.orEmpty(),
            notKnown = taken.indices.filter { taken[it] == Taken.NOT_KNOWN },
            refused = taken.indices.filter { taken[it] == Taken.REFUSED },
        )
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

    fun tally(ask: PlaylistAsk, done: BookBatch): String =
        "${ask.changes.size} change(s) $counts, ${done.refused.size} refused, ${done.notKnown.size} not known"

    private fun count(what: String) {
        counts.merge(what, 1, Int::plus)
    }

    private fun take(change: PlaylistChange): Taken = when (change.does) {
        Does.MAKE -> make(change)
        Does.RENAME -> done { onLive(change) { it.copy(name = change.name ?: it.name, changedAt = at) } }
        Does.ADD -> add(change)
        Does.REMOVE -> done { onLive(change) { it.without(change) } }
        Does.DELETE -> done { live(change.list)?.let { delete(it, change) } }
        Does.BRING_BACK -> done { bringBack(change) }
        else -> Taken.NOT_KNOWN
    }

    private fun done(work: () -> Unit): Taken {
        work()
        return Taken.YES
    }

    private fun live(id: String): BookList? = lists[id] ?: lists.values.firstOrNull { id in it.aka }

    private fun remembered(id: String): BookDeleted? = deleted[id] ?: deleted.values.firstOrNull { id in it.list.aka }

    private fun put(list: BookList) {
        lists[list.id] = list
    }

    private fun onLive(change: PlaylistChange, edit: (BookList) -> BookList) {
        live(change.list)?.let { put(edit(it)) }
    }

    private fun make(change: PlaylistChange): Taken {
        val name = change.name.orEmpty()
        val marks = setOfNotNull(change.mark)
        val same = live(change.list) ?: lists.values.firstOrNull { it.isAlso(name, change) }
        return when {
            same != null -> done {
                if (same.id != change.list && change.list !in same.aka) count("joined by name")
                val aka = same.aka + (setOf(change.list) - same.id)
                put(same.copy(marks = same.marks + marks, aka = aka, changedAt = at))
            }
            change.fromBackup && wasDeleted(change.list, name) -> Taken.REFUSED
            else -> done {
                val before = remembered(change.list)
                val id = before?.list?.id ?: change.list
                deleted.remove(id)
                put(
                    BookList(
                        id = id,
                        name = name,
                        createdAtMs = change.createdAtMs ?: nowMs,
                        marks = marks,
                        changedAt = at,
                        gone = before?.asGone().orEmpty(),
                        aka = before?.list?.aka.orEmpty(),
                    ),
                )
            }
        }
    }

    private fun BookList.isAlso(name: String, change: PlaylistChange) =
        sameName(this.name, name) && change.apart.none { it == id || it in aka }

    private fun wasDeleted(id: String, name: String) =
        remembered(id) != null || deleted.values.any { sameName(it.list.name, name) }

    private fun add(change: PlaylistChange): Taken {
        val key = change.key ?: return Taken.NOT_KNOWN
        val mark = change.mark ?: return Taken.NOT_KNOWN
        val body = change.item ?: return done { count("removed before it was sent") }
        val list = live(change.list)
        if (heardBefore(list, change.list, key, mark)) return done { count("late repeat") }
        val removedBefore = if (list != null) key in list.gone else remembered(change.list) != null
        if (change.fromBackup && (list == null || removedBefore)) return Taken.REFUSED
        val onto = list ?: broughtBackBy(change)
        val there = onto.items.firstOrNull { it.key == key }
        val onlyOn = if (there == null) change.onlyOn else there.onlyOn
        val item = BookItem(key, there?.marks.orEmpty() + mark, 0, at, at, onlyOn, there?.item ?: body)
        put(if (there != null) onto.replacing(item.copy(place = there.place)) else onto.with(item, change.after))
        return Taken.YES
    }

    private fun heardBefore(list: BookList?, id: String, key: String, mark: String): Boolean {
        val held = list?.items?.firstOrNull { it.key == key } ?: list?.gone?.get(key)?.was
            ?: remembered(id)?.list?.items?.firstOrNull { it.key == key }
        return held != null && mark in held.marks
    }

    /** A device added to a list that another deleted meanwhile: the list comes back with that alone. */
    private fun broughtBackBy(change: PlaylistChange): BookList {
        count("came back by an add")
        val before = remembered(change.list)
        return BookList(
            id = before?.list?.id ?: change.list,
            name = before?.list?.name ?: change.name.orEmpty(),
            createdAtMs = before?.list?.createdAtMs ?: nowMs,
            marks = emptySet(),
            changedAt = at,
            gone = before?.asGone().orEmpty(),
            aka = before?.list?.aka.orEmpty(),
        )
    }

    private fun BookDeleted.asGone(): Map<String, BookGone> =
        list.gone + list.items.associate { it.key to BookGone(at, atMs, it) }

    private fun BookList.replacing(item: BookItem): BookList =
        copy(items = items.map { if (it.key == item.key) item else it })

    private fun BookList.with(item: BookItem, after: String?): BookList {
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
        val spread = if (place != low) put else put.mapIndexed { i, it -> it.copy(place = i * GAP, changedAt = at) }
        return copy(items = spread, gone = gone - item.key)
    }

    private fun BookList.without(change: PlaylistChange): BookList {
        val item = items.firstOrNull { it.key == change.key } ?: return this
        val left = item.marks - change.saw.toSet()
        if (left.isNotEmpty()) {
            count("kept, added again elsewhere")
            return replacing(item.copy(marks = left, changedAt = at, bodyAt = at))
        }
        return copy(items = items - item, gone = gone + (item.key to BookGone(at, nowMs, item)))
    }

    private fun delete(list: BookList, change: PlaylistChange) {
        val saw = change.saw.toSet()
        val (kept, removed) = list.items.partition { (it.marks - saw).isNotEmpty() }
        val before = deleted[list.id]?.list?.items.orEmpty().filter { old -> removed.none { it.key == old.key } }
        deleted[list.id] = BookDeleted(list.copy(items = before + removed), at, nowMs, change.by)
        val unseen = list.marks - saw
        if (kept.isEmpty() && unseen.isEmpty()) {
            lists.remove(list.id)
            return
        }
        count("deleted but kept, changed elsewhere")
        put(
            list.copy(
                marks = unseen,
                changedAt = at,
                items = kept.map { it.copy(marks = it.marks - saw, changedAt = at, bodyAt = at) },
                gone = list.gone + removed.associate { it.key to BookGone(at, nowMs, it) },
            ),
        )
    }

    private fun bringBack(change: PlaylistChange) {
        val held = remembered(change.list) ?: return
        val mark = change.mark ?: return
        deleted.remove(held.list.id)
        val now = lists[held.list.id]
        val there = now?.items.orEmpty()
        val back = held.list.items.filter { old -> there.none { it.key == old.key } }
        val together = back.map { it.copy(marks = setOf(mark), bodyAt = at) } + there
        put(
            held.list.copy(
                name = now?.name ?: held.list.name,
                marks = now?.marks.orEmpty() + mark,
                changedAt = at,
                items = together.mapIndexed { i, it -> it.copy(place = i * GAP, changedAt = at) },
                gone = now?.gone ?: held.list.gone - back.map { it.key }.toSet(),
            ).let { it.copy(gone = it.gone - together.map { item -> item.key }.toSet()) },
        )
    }

    internal companion object {
        const val GAP = 1L shl 20

        fun sameName(one: String, other: String): Boolean = one.trim().equals(other.trim(), ignoreCase = true)
    }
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
