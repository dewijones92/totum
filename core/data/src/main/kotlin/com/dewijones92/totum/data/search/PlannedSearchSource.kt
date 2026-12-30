package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.domain.FuzzyMatch
import com.dewijones92.totum.domain.FuzzyQuery
import com.dewijones92.totum.domain.SearchQueryPlan
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Decorates a remote [SearchSource] with [FuzzyQuery.remotePlan]:
 * - Plain queries pass straight through untouched.
 * - Operator queries send clean base or OR-branch queries and filter the returned [SearchHit]s locally.
 */
public class PlannedSearchSource(private val delegate: SearchSource) : SearchSource {

    override suspend fun search(query: SearchQuery, limit: Int, after: PageToken?): SearchOutcome {
        return when (val plan = FuzzyMatch.query(query.value).remotePlan()) {
            is SearchQueryPlan.PassThrough -> delegate.search(query, limit, after)
            is SearchQueryPlan.Planned -> searchPlanned(query, plan, limit, after)
        }
    }

    override fun updates(query: SearchQuery, limit: Int): Flow<SearchOutcome> {
        return when (val plan = FuzzyMatch.query(query.value).remotePlan()) {
            is SearchQueryPlan.PassThrough -> delegate.updates(query, limit)
            is SearchQueryPlan.Planned -> updatesPlanned(query, plan, limit)
        }
    }

    private suspend fun searchPlanned(
        original: SearchQuery,
        plan: SearchQueryPlan.Planned,
        limit: Int,
        after: PageToken?,
    ): SearchOutcome {
        logPlan("search", original.value.length, plan)
        return searchPlannedBranches(
            plan = plan,
            single = { branch -> delegate.search(SearchQuery(branch), limit, after).filterLocally(plan.filter) },
            fetchBranch = { branch -> delegate.search(SearchQuery(branch), limit, after = null) },
            merge = { outcomes, pending -> mergeOutcomes(outcomes, plan.filter, pending) },
            after = after,
        )
    }

    private fun updatesPlanned(
        original: SearchQuery,
        plan: SearchQueryPlan.Planned,
        limit: Int,
    ): Flow<SearchOutcome> {
        logPlan("search", original.value.length, plan)
        return updatesPlannedBranches(
            plan = plan,
            single = { branch -> delegate.updates(SearchQuery(branch), limit).map { it.filterLocally(plan.filter) } },
            updatesBranch = { branch -> delegate.updates(SearchQuery(branch), limit) },
            merge = { outcomes, pending -> mergeOutcomes(outcomes, plan.filter, pending) },
        )
    }

    private fun SearchOutcome.filterLocally(filter: FuzzyQuery): SearchOutcome {
        if (this !is SearchOutcome.Success) return this
        val raw = page.items
        val kept = raw.filter { it.matchesQuery(filter) }
        val notes = extraFilterNotes(raw.size, kept.size, stillWaitingFor.isEmpty(), notes)
        return copy(page = Page(kept, page.next), notes = notes)
    }

    private fun mergeOutcomes(
        outcomes: List<SearchOutcome>,
        filter: FuzzyQuery,
        pendingBranches: Int,
    ): SearchOutcome {
        val successes = outcomes.filterIsInstance<SearchOutcome.Success>()
        if (successes.isEmpty()) {
            return if (pendingBranches > 0) {
                SearchOutcome.Success(Page.last(emptyList()), stillWaitingFor = listOf(WAITING_MORE_RESULTS))
            } else {
                outcomes.filterIsInstance<SearchOutcome.Failure>().firstOrNull()
                    ?: SearchOutcome.Success(Page.last(emptyList()))
            }
        }
        val merged = linkedMapOf<String, SearchHit>()
        successes.forEach { success ->
            success.page.items.forEach { hit -> merged.putIfAbsent(hit.dedupKey(), hit) }
        }
        val raw = merged.values.toList()
        val kept = raw.filter { it.matchesQuery(filter) }
        val waiting = waitingForBranches(successes.flatMap { it.stillWaitingFor }, pendingBranches)
        val final = waiting.isEmpty() && pendingBranches == 0
        val existingNotes = successes.flatMap { it.notes }.distinct()
        val notes = extraFilterNotes(raw.size, kept.size, final, existingNotes)
        return SearchOutcome.Success(Page.last(kept), stillWaitingFor = waiting, notes = notes)
    }
}
