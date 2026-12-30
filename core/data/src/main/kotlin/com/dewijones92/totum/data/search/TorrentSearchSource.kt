package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.data.torrent.HomeTorrentServer
import com.dewijones92.totum.data.torrent.ReleaseQuality
import com.dewijones92.totum.data.torrent.TorrentCategory
import com.dewijones92.totum.data.torrent.TorrentResult
import com.dewijones92.totum.data.torrent.TorrentSearchResult
import com.dewijones92.totum.data.torrent.TorrentTrust
import com.dewijones92.totum.data.torrent.Uploader
import com.dewijones92.totum.data.torrent.withSharedPosters
import com.dewijones92.totum.domain.FuzzyMatch
import com.dewijones92.totum.domain.FuzzyQuery
import com.dewijones92.totum.domain.SearchQueryPlan
import com.dewijones92.totum.domain.formatBytes
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * The home server's torrents, as ordinary search results.
 *
 * An adapter and nothing more: it exists so torrents arrive through the SAME seam as podcasts
 * and videos, rather than as a fourth thing the search screen has to know about. That is the
 * project's first law doing its job — the whole feature reaches the UI as one more `SearchHit`.
 *
 * Answers in one shot, like the iTunes directory: Prowlarr aggregates its indexers and returns
 * everything at once, so [Page.last] is a complete answer rather than a special case.
 */
public class TorrentSearchSource(
    private val server: HomeTorrentServer,
    private val now: () -> Instant = Instant::now,
    private val category: TorrentCategory = TorrentCategory.ANY,
    private val prefersTenBitHevc: () -> Boolean = { true },
) : SearchSource {

    override suspend fun search(query: SearchQuery, limit: Int, after: PageToken?): SearchOutcome {
        // No paging to continue: a second page would repeat the first, so an empty one is the
        // honest answer rather than searching the same thing again.
        if (after != null) return SearchOutcome.Success(Page.last(emptyList()))
        return when (val plan = FuzzyMatch.query(query.value).remotePlan()) {
            is SearchQueryPlan.PassThrough -> server.search(query.value, category).asOutcome(limit)
            is SearchQueryPlan.Planned -> searchPlanned(query, plan, limit)
        }
    }

    override fun updates(query: SearchQuery, limit: Int): Flow<SearchOutcome> =
        when (val plan = FuzzyMatch.query(query.value).remotePlan()) {
            is SearchQueryPlan.PassThrough ->
                server.searchUpdates(query.value, category).map { it.asOutcome(limit) }
            is SearchQueryPlan.Planned -> updatesPlanned(query, plan, limit)
        }

    private suspend fun searchPlanned(
        original: SearchQuery,
        plan: SearchQueryPlan.Planned,
        limit: Int,
    ): SearchOutcome {
        logPlan("torrent", original.value.length, plan)
        if (plan.remoteQueries.isEmpty()) return SearchOutcome.Success(Page.last(emptyList()))
        if (plan.remoteQueries.size == 1) {
            return server.search(plan.remoteQueries.single(), category).asOutcome(limit, plan.filter)
        }
        val results = coroutineScope {
            plan.remoteQueries.map { branch -> async { server.search(branch, category) } }.awaitAll()
        }
        return mergeTorrentResults(results, pendingBranches = 0).asOutcome(limit, plan.filter)
    }

    private fun updatesPlanned(
        original: SearchQuery,
        plan: SearchQueryPlan.Planned,
        limit: Int,
    ): Flow<SearchOutcome> {
        logPlan("torrent", original.value.length, plan)
        if (plan.remoteQueries.isEmpty()) return flowOf(SearchOutcome.Success(Page.last(emptyList())))
        if (plan.remoteQueries.size == 1) {
            return server.searchUpdates(plan.remoteQueries.single(), category)
                .map { it.asOutcome(limit, plan.filter) }
        }
        return channelFlow {
            val state = TorrentBranchState(plan.remoteQueries.size, limit, plan.filter)
            plan.remoteQueries.forEachIndexed { index, branch ->
                launch { collectBranch(index, branch, state, this@channelFlow) }
            }
        }
    }

    private suspend fun collectBranch(
        index: Int,
        branch: String,
        state: TorrentBranchState,
        out: ProducerScope<SearchOutcome>,
    ) {
        server.searchUpdates(branch, category).collect { update ->
            out.send(state.onUpdate(index, update).asOutcome(state.limit, state.filter))
        }
        state.onComplete(index)?.let { out.send(it.asOutcome(state.limit, state.filter)) }
    }

    private fun TorrentSearchResult.asOutcome(limit: Int, filter: FuzzyQuery? = null): SearchOutcome = when (this) {
        is TorrentSearchResult.Failure -> SearchOutcome.Failure(detail, slow)
        is TorrentSearchResult.Success -> {
            val final = stillWaitingFor.isEmpty()
            val (hits, notes) = results.toHits(limit, final, filter)
            SearchOutcome.Success(Page.last(hits), stillWaitingFor, notes)
        }
    }

    /**
     * Best-seeded first, HERE rather than in the HTTP client.
     *
     * With twenty copies of one film the seeder count is the whole basis for choosing, and a
     * result with none will never play however good its name looks. Ordering is a presentation
     * decision, so it lives with the other presentation decisions instead of being re-derived by
     * every implementation of the port.
     */
    private fun List<TorrentResult>.toHits(
        limit: Int,
        final: Boolean,
        filter: FuzzyQuery?,
    ): Pair<List<SearchHit>, List<String>> {
        val books = if (category == TorrentCategory.ANY) count { it.audiobook } else 0
        if (final && books > 0) Diag.log("torrent", "$books audiobook result(s) left to the audiobook section")
        val withPosters = withSharedPosters(filter { category != TorrentCategory.ANY || !it.audiobook })
        val matched = if (filter == null) {
            withPosters
        } else {
            withPosters.filter { it.matches(filter) }.also { kept ->
                if (final) {
                    Diag.log("torrent", "dewidebug query filter kept ${kept.size} of ${withPosters.size} result(s)")
                }
            }
        }
        val judged = matched.map { it to TorrentTrust.of(it, now()) }
        val tenBitFirst = prefersTenBitHevc()
        val shown = judged.sortedWith(
            compareBy<Pair<TorrentResult, TorrentTrust>> { it.second.flagged }
                .thenByDescending { healthBand(it.first.seeders) }
                .thenByDescending { tenBitFirst && ReleaseQuality.isTenBitHevc(it.first.title) }
                .thenByDescending { it.first.seeders }
        )
            .take(limit)
        if (final && tenBitFirst) {
            val tenBit = judged.count { ReleaseQuality.isTenBitHevc(it.first.title) }
            Diag.log(
                "torrent",
                "10-bit HEVC preferred within each health band: $tenBit of ${judged.size} result(s) are"
            )
        }
        if (final) logTrust(judged, shown)
        if (final) logPosters(judged.map { it.first })
        val notes = if (filter != null) {
            extraFilterNotes(withPosters.size, matched.size, final, emptyList())
        } else {
            emptyList()
        }
        val hits = shown.map { (torrent, trust) ->
            SearchHit.Torrent(
                title = torrent.title,
                subtitle = torrent.describe(),
                artworkUrl = torrent.artworkUrl?.let(HttpUrl::parse),
                link = torrent.link,
                seeders = torrent.seeders,
                sizeBytes = torrent.sizeBytes,
                indexer = torrent.indexer,
                trust = trust.chips,
                flagged = trust.flagged,
                resolution = ReleaseQuality.resolutionOf(torrent.title),
                trusted = TorrentTrust.standing(torrent) in TRUSTED,
                category = category,
            )
        }
        return hits to notes
    }

    private fun logTrust(judged: List<Judged>, shown: List<Judged>) {
        if (judged.isEmpty()) return
        val standings = judged.groupingBy { TorrentTrust.standing(it.first) }.eachCount()
            .entries.joinToString { "${it.key}=${it.value}" }
        val flagged = judged.filter { it.second.flagged }
        val sortedDown = flagged.take(FLAGGED_NAMED).joinToString("; ") { (torrent, trust) ->
            "\"${torrent.title}\" (${torrent.seeders} seeders): ${trust.flags.joinToString()}"
        }
        Diag.log(
            "torrent",
            "trust of ${judged.size} result(s), ${shown.size} shown: uploaders $standings; " +
                "${flagged.size} flagged and sorted down" + if (flagged.isEmpty()) "" else ": $sortedDown",
        )
    }

    /** Seeders and size ARE the decision, so they are the subtitle rather than a detail view. */
    private fun TorrentResult.describe(): String =
        (if (seedersReported) "$seeders seeders · " else "") + formatBytes(sizeBytes) +
            (indexer?.let { " · $it" } ?: "")

    private fun healthBand(seeders: Int): Int = HEALTH_BANDS.count { seeders >= it }

    private fun logPosters(results: List<TorrentResult>) {
        val own = results.count { it.posterUrl != null }
        val byImdb = results.count { it.posterUrl == null && it.imdbId != null }
        val none = results.count { it.artworkUrl == null }
        Diag.log(
            "torrent",
            "posters: $own from the site, $byImdb by IMDb id " +
                "(some borrowed from a copy of the same work), $none without",
        )
    }

    private companion object {
        val HEALTH_BANDS = listOf(1, 5, 20)
        const val FLAGGED_NAMED = 3
        val TRUSTED = setOf(Uploader.VIP, Uploader.TRUSTED, Uploader.OFFICIAL)
    }
}

private fun TorrentResult.matches(filter: FuzzyQuery): Boolean = FuzzyMatch.matches(
    filter,
    FuzzyMatch.text(listOf(title, indexer, uploaderName), sizeBytes = sizeBytes.takeIf { it > 0L }),
)

private typealias Judged = Pair<TorrentResult, TorrentTrust>
