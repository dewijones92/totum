package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.torrent.TorrentLink
import com.dewijones92.totum.data.torrent.TorrentSearchResult
import com.dewijones92.totum.data.torrent.onePerTorrent
import com.dewijones92.totum.domain.FuzzyMatch
import com.dewijones92.totum.domain.FuzzyQuery
import com.dewijones92.totum.domain.SearchQueryPlan
import com.dewijones92.totum.domain.searchableText
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal fun logPlan(tag: String, queryLength: Int, plan: SearchQueryPlan.Planned) {
    val capped = if (plan.totalBranches > plan.remoteQueries.size) {
        " (capped from ${plan.totalBranches})"
    } else {
        ""
    }
    Diag.log(
        tag,
        "dewidebug query plan ($queryLength chars): ${plan.filter.describeShape()} -> " +
            "${plan.remoteQueries.size} remote query(ies)$capped",
    )
}

internal fun extraFilterNotes(
    rawCount: Int,
    keptCount: Int,
    final: Boolean,
    existing: List<String>,
): List<String> {
    if (!final || rawCount == 0 || keptCount > 0) return existing
    val note = filteredEmptyNote(rawCount)
    return if (note in existing) existing else existing + note
}

internal fun filteredEmptyNote(rawCount: Int): String =
    "🔍 $rawCount result(s) arrived, but none matched your extra filter"

internal fun SearchHit.matchesQuery(filter: FuzzyQuery): Boolean =
    FuzzyMatch.matches(filter, FuzzyMatch.text(searchableFields(), sizeBytes = searchableSizeBytes()))

internal fun SearchHit.searchableFields(): List<String?> = when (this) {
    is SearchHit.Torrent -> listOf(title, subtitle, indexer)
    is SearchHit.Video -> listOf(title, subtitle)
    is SearchHit.Podcast -> listOf(title, subtitle)
    is SearchHit.Song -> listOf(title, artist, album)
    is SearchHit.Album -> listOf(title, ref.artist, ref.year)
    is SearchHit.Artist -> listOf(title, subtitle)
    is SearchHit.Book -> listOf(title, subtitle)
    is SearchHit.Programme -> listOf(title, subtitle)
    is SearchHit.Yours -> playable.item.searchableText
    is SearchHit.YoursSeries -> listOf(title, year?.toString())
}

internal fun SearchHit.searchableSizeBytes(): Long? = when (this) {
    is SearchHit.Torrent -> sizeBytes.takeIf { it > 0L }
    else -> null
}

internal fun SearchHit.dedupKey(): String = when (this) {
    is SearchHit.Video -> "video:${watchUrl.value}"
    is SearchHit.Podcast -> "podcast:${feedUrl.value}"
    is SearchHit.Song -> "song:${song.videoId}"
    is SearchHit.Album -> "album:${ref.browseId}"
    is SearchHit.Artist -> "artist:${ref.browseId}"
    is SearchHit.Book -> "book:$identifier"
    is SearchHit.Programme -> "bbc:$pid"
    is SearchHit.Torrent -> "torrent:${link.dedupKey()}"
    is SearchHit.YoursHit -> "yours:$sortKey"
}

private fun TorrentLink.dedupKey(): String = when (this) {
    is TorrentLink.Magnet -> INFO_HASH.find(uri)?.groupValues?.get(1)?.lowercase() ?: uri
    is TorrentLink.ViaIndexer -> path
}

private val INFO_HASH = Regex("""btih:([0-9A-Fa-f]{40})""")

internal class TorrentBranchState(count: Int, val limit: Int, val filter: FuzzyQuery) {
    private val gate = Mutex()
    private val latest = arrayOfNulls<TorrentSearchResult>(count)
    private val finished = BooleanArray(count)

    suspend fun onUpdate(index: Int, update: TorrentSearchResult): TorrentSearchResult = gate.withLock {
        latest[index] = update
        mergeTorrentResults(latest.filterNotNull(), finished.count { !it })
    }

    suspend fun onComplete(index: Int): TorrentSearchResult? = gate.withLock {
        finished[index] = true
        val answered = latest.filterNotNull()
        if (answered.isEmpty()) null else mergeTorrentResults(answered, finished.count { !it })
    }
}

internal fun mergeTorrentResults(
    outcomes: List<TorrentSearchResult>,
    pendingBranches: Int,
): TorrentSearchResult {
    val successes = outcomes.filterIsInstance<TorrentSearchResult.Success>()
    if (successes.isEmpty()) {
        return outcomes.filterIsInstance<TorrentSearchResult.Failure>().firstOrNull()
            ?: TorrentSearchResult.Success(emptyList())
    }
    val merged = onePerTorrent(successes.flatMap { it.results })
    val waiting = buildList {
        addAll(successes.flatMap { it.stillWaitingFor })
        if (pendingBranches > 0 && isEmpty()) add("more results")
    }.distinct()
    return TorrentSearchResult.Success(merged, waiting)
}
