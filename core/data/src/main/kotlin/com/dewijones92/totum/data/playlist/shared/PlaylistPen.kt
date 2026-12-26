package com.dewijones92.totum.data.playlist.shared

/** Writes one batch of changes into a [SharedPlaylistBook]. */
internal class PlaylistPen(from: SharedPlaylistBook, private val nowMs: Long) {
    private val desk = PlaylistDesk(from, nowMs)
    private val at get() = desk.at

    private enum class Taken { YES, REFUSED, NOT_KNOWN }

    fun write(ask: PlaylistAsk): BookBatch {
        val taken = ask.changes.map { change ->
            desk.turnOver()
            take(change).also { desk.count(if (it == Taken.YES) change.does else it.name.lowercase()) }
        }
        return BookBatch(
            id = ask.batch.orEmpty(),
            notKnown = taken.indices.filter { taken[it] == Taken.NOT_KNOWN },
            refused = taken.indices.filter { taken[it] == Taken.REFUSED },
            joined = desk.joined(ask.changes.mapTo(LinkedHashSet()) { it.list }),
        )
    }

    fun book(done: BookBatch): SharedPlaylistBook = desk.book(done)

    fun tally(ask: PlaylistAsk, done: BookBatch): String =
        "${ask.changes.size} change(s) ${desk.counts}, ${done.refused.size} refused, ${done.notKnown.size} not known"

    private fun take(change: PlaylistChange): Taken = when (change.does) {
        Does.MAKE -> make(change)
        Does.RENAME -> done { onLive(change) { it.copy(name = change.name ?: it.name, changedAt = at) } }
        Does.ADD -> add(change)
        Does.REMOVE -> done { onLive(change) { it.without(change) } }
        Does.DELETE -> done { desk.live(change.list)?.let { delete(it, change) } }
        Does.BRING_BACK -> done { bringBack(change) }
        else -> Taken.NOT_KNOWN
    }

    private fun done(work: () -> Unit): Taken {
        work()
        return Taken.YES
    }

    private fun onLive(change: PlaylistChange, edit: (BookList) -> BookList) {
        desk.live(change.list)?.let { desk.put(edit(it)) }
    }

    private fun make(change: PlaylistChange): Taken {
        val name = change.name.orEmpty()
        val marks = setOfNotNull(change.mark)
        val same = desk.live(change.list) ?: desk.lists.values.firstOrNull { it.isAlso(name, change) }
        return when {
            same != null -> done {
                if (same.id != change.list && change.list !in same.aka) desk.count("joined by name")
                val aka = same.aka + (setOf(change.list) - same.id)
                desk.put(same.copy(marks = same.marks + marks, aka = aka, changedAt = at))
            }
            change.fromBackup && desk.wasDeleted(change.list, name) -> Taken.REFUSED
            else -> done {
                val before = desk.remembered(change.list)
                val id = before?.list?.id ?: change.list
                desk.deleted.remove(id)
                desk.put(
                    BookList(
                        id = id,
                        name = name,
                        createdAtMs = change.createdAtMs ?: nowMs,
                        marks = marks,
                        changedAt = at,
                        gone = before?.asGone(at).orEmpty(),
                        aka = before?.list?.aka.orEmpty(),
                    ),
                )
            }
        }
    }

    private fun BookList.isAlso(name: String, change: PlaylistChange) =
        sameName(this.name, name) && change.apart.none { it == id || it in aka }

    private fun add(change: PlaylistChange): Taken {
        val key = change.key ?: return Taken.NOT_KNOWN
        val mark = change.mark ?: return Taken.NOT_KNOWN
        val body = change.item ?: return done { desk.count("removed before it was sent") }
        val list = desk.live(change.list)
        if (desk.heardBefore(list, change.list, key, mark)) return done { desk.count("late repeat") }
        val removedBefore = if (list != null) key in list.gone else desk.remembered(change.list) != null
        if (change.fromBackup && (list == null || removedBefore)) return Taken.REFUSED
        val onto = list ?: broughtBackBy(change)
        val there = onto.items.firstOrNull { it.key == key }
        val onlyOn = if (there == null) change.onlyOn else there.onlyOn
        val item = BookItem(key, there?.marks.orEmpty() + mark, 0, at, at, onlyOn, there?.item ?: body)
        desk.put(
            if (there != null) onto.replacing(item.copy(place = there.place)) else onto.with(item, change.after, at),
        )
        return Taken.YES
    }

    /** A device added to a list that another deleted meanwhile: the list comes back with that alone. */
    private fun broughtBackBy(change: PlaylistChange): BookList {
        desk.count("came back by an add")
        val before = desk.remembered(change.list)
        return BookList(
            id = before?.list?.id ?: change.list,
            name = before?.list?.name ?: change.name.orEmpty(),
            createdAtMs = before?.list?.createdAtMs ?: nowMs,
            marks = emptySet(),
            changedAt = at,
            gone = before?.asGone(at).orEmpty(),
            aka = before?.list?.aka.orEmpty(),
        )
    }

    private fun BookList.without(change: PlaylistChange): BookList {
        val item = items.firstOrNull { it.key == change.key } ?: return this
        val left = item.marks - change.saw.toSet()
        if (left.isNotEmpty()) {
            desk.count("kept, added again elsewhere")
            return replacing(item.copy(marks = left, changedAt = at, bodyAt = at))
        }
        return copy(items = items - item, gone = gone + (item.key to BookGone(at, nowMs, item)))
    }

    private fun delete(list: BookList, change: PlaylistChange) {
        val saw = change.saw.toSet()
        val (kept, removed) = list.items.partition { (it.marks - saw).isNotEmpty() }
        val before = desk.deleted[list.id]?.list?.items.orEmpty().filter { old -> removed.none { it.key == old.key } }
        desk.deleted[list.id] = BookDeleted(list.copy(items = before + removed), at, nowMs, change.by)
        val unseen = list.marks - saw
        if (kept.isEmpty() && unseen.isEmpty()) {
            desk.lists.remove(list.id)
            return
        }
        desk.count("deleted but kept, changed elsewhere")
        desk.put(
            list.copy(
                marks = unseen,
                changedAt = at,
                items = kept.map { it.copy(marks = it.marks - saw, changedAt = at, bodyAt = at) },
                gone = list.gone + removed.associate { it.key to BookGone(at, nowMs, it) },
            ),
        )
    }

    private fun bringBack(change: PlaylistChange) {
        val held = desk.remembered(change.list) ?: return
        val mark = change.mark ?: return
        desk.deleted.remove(held.list.id)
        desk.isItselfAgain(held.list.id)
        val now = desk.lists[held.list.id]
        val there = now?.items.orEmpty()
        val back = held.list.items.filter { old -> there.none { it.key == old.key } }
        val together = back.map { it.copy(marks = setOf(mark), bodyAt = at) } + there
        desk.put(
            held.list.copy(
                name = now?.name ?: held.list.name,
                marks = now?.marks.orEmpty() + mark,
                changedAt = at,
                items = together.mapIndexed { i, one -> one.copy(place = i * GAP, changedAt = at) },
                gone = now?.gone ?: held.list.gone - back.map { it.key }.toSet(),
            ).let { it.copy(gone = it.gone - together.map { item -> item.key }.toSet()) },
        )
    }
}
