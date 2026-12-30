package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.torrent.TorrentSearchResult
import com.dewijones92.totum.data.torrent.dedupKey
import com.dewijones92.totum.data.torrent.onePerTorrent
import com.dewijones92.totum.domain.FuzzyMatch
import com.dewijones92.totum.domain.FuzzyQuery
import com.dewijones92.totum.domain.SearchQueryPlan
import com.dewijones92.totum.domain.searchableText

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

internal fun mergeTorrentResults(
    outcomes: List<TorrentSearchResult>,
    pendingBranches: Int,
): TorrentSearchResult {
    val successes = outcomes.filterIsInstance<TorrentSearchResult.Success>()
    if (successes.isEmpty()) {
        return if (pendingBranches > 0) {
            TorrentSearchResult.Success(emptyList(), listOf(WAITING_MORE_RESULTS))
        } else {
            outcomes.filterIsInstance<TorrentSearchResult.Failure>().firstOrNull()
                ?: TorrentSearchResult.Success(emptyList())
        }
    }
    val merged = onePerTorrent(successes.flatMap { it.results })
    val waiting = waitingForBranches(successes.flatMap { it.stillWaitingFor }, pendingBranches)
    return TorrentSearchResult.Success(merged, waiting)
}
