package com.dewijones92.totum.data.playlist.shared

/** What changed since the number the device holds, a page at a time and oldest first. */
internal fun SharedPlaylistBook.newsFor(ask: PlaylistAsk, done: BookBatch): PlaylistNews {
    val held = judge(ask.heard).let { number ->
        if (ask.fromTheStart && number is HeldNumber.Fits) HeldNumber.Fits(0, removalsForgotten = true) else number
    }
    val upTo = pageEnd(held.from)
    val range = (held.from + 1)..upTo
    val names = ask.changes.mapTo(LinkedHashSet()) { it.list }
        .mapNotNull { named -> lists.values.firstOrNull { named in it.aka }?.let { named to it.id } }.toMap()
    val sent = ask.changes.filter { it.does == Does.ADD }.mapTo(HashSet()) { (names[it.list] ?: it.list) to it.key }
    val fits = held is HeldNumber.Fits
    return PlaylistNews(
        number = numberAt(upTo),
        lists = lists.values.mapNotNull { it.newsIn(range, sent, withRemovals = fits) },
        goneLists = deleted.values.filter { fits && it.at in range && it.list.id !in lists }.map { it.list.id },
        onlyThese = keysLeft().takeIf { held is HeldNumber.Fits && held.removalsForgotten },
        joined = names,
        notKnown = done.notKnown,
        refused = done.refused,
        more = upTo < at,
        joinAgain = held == HeldNumber.NotOurs,
        deleted = recentlyDeleted().takeIf { !fits || (upTo == at && at > held.from) },
    )
}

private fun SharedPlaylistBook.pageEnd(from: Long): Long {
    val numbers = lists.values.asSequence().flatMap { it.items }.map { it.changedAt }.filter { it > from }
        .sorted().take(SharedPlaylistBook.ITEMS_AN_ANSWER + 1).toList()
    return if (numbers.size > SharedPlaylistBook.ITEMS_AN_ANSWER) {
        numbers[SharedPlaylistBook.ITEMS_AN_ANSWER - 1]
    } else {
        at
    }
}

private fun SharedPlaylistBook.keysLeft() = lists.mapValues { (_, list) -> list.items.map { it.key } }

private fun BookList.newsIn(range: LongRange, sent: Set<Pair<String, String?>>, withRemovals: Boolean): ListNews? {
    val changed = items.filter { it.changedAt in range }
    val left = gone.filterValues { withRemovals && it.at in range }.keys.toList()
    if (changed.isEmpty() && left.isEmpty() && changedAt !in range) return null
    return ListNews(
        id = id,
        name = name,
        createdAtMs = createdAtMs,
        marks = marks.toList(),
        items = changed.map { held ->
            val whole = held.bodyAt in range && (id to held.key) !in sent
            ItemNews(held.key, held.marks.toList(), held.place, held.onlyOn, held.item.takeIf { whole })
        },
        gone = left,
    )
}

public fun SharedPlaylistBook.recentlyDeleted(): List<DeletedPlaylist> = deleted.values
    .filter { it.list.items.isNotEmpty() || it.list.id !in lists }
    .sortedByDescending { it.at }
    .map { DeletedPlaylist(it.list.id, it.list.name, it.list.items.size, it.atMs, it.by) }
