package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.domain.FuzzyMatch
import com.dewijones92.totum.domain.FuzzyQuery
import com.dewijones92.totum.domain.SearchQueryPlan
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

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
        if (plan.remoteQueries.isEmpty()) return SearchOutcome.Success(Page.last(emptyList()))
        if (plan.remoteQueries.size == 1) {
            return delegate.search(SearchQuery(plan.remoteQueries.single()), limit, after)
                .filterLocally(plan.filter)
        }
        if (after != null) return SearchOutcome.Success(Page.last(emptyList()))
        val outcomes = coroutineScope {
            plan.remoteQueries.map { branch ->
                async { delegate.search(SearchQuery(branch), limit, after = null) }
            }.awaitAll()
        }
        return mergeOutcomes(outcomes, plan.filter, pendingBranches = 0)
    }

    private fun updatesPlanned(
        original: SearchQuery,
        plan: SearchQueryPlan.Planned,
        limit: Int,
    ): Flow<SearchOutcome> {
        logPlan("search", original.value.length, plan)
        if (plan.remoteQueries.isEmpty()) return flowOf(SearchOutcome.Success(Page.last(emptyList())))
        if (plan.remoteQueries.size == 1) {
            return delegate.updates(SearchQuery(plan.remoteQueries.single()), limit)
                .map { it.filterLocally(plan.filter) }
        }
        return channelFlow {
            val state = BranchMergeState(plan.remoteQueries.size, plan.filter)
            plan.remoteQueries.forEachIndexed { index, branch ->
                launch { collectBranch(index, branch, limit, state, this@channelFlow) }
            }
        }
    }

    private suspend fun collectBranch(
        index: Int,
        branch: String,
        limit: Int,
        state: BranchMergeState,
        out: ProducerScope<SearchOutcome>,
    ) {
        delegate.updates(SearchQuery(branch), limit).collect { outcome ->
            out.send(state.onUpdate(index, outcome))
        }
        state.onComplete(index)?.let { out.send(it) }
    }

    private fun SearchOutcome.filterLocally(filter: FuzzyQuery): SearchOutcome {
        if (this !is SearchOutcome.Success) return this
        val raw = page.items
        val kept = raw.filter { it.matchesQuery(filter) }
        val notes = extraFilterNotes(raw.size, kept.size, stillWaitingFor.isEmpty(), notes)
        return copy(page = Page(kept, page.next), notes = notes)
    }

    private inner class BranchMergeState(count: Int, private val filter: FuzzyQuery) {
        private val gate = Mutex()
        private val latest = arrayOfNulls<SearchOutcome>(count)
        private val finished = BooleanArray(count)

        suspend fun onUpdate(index: Int, outcome: SearchOutcome): SearchOutcome = gate.withLock {
            latest[index] = outcome
            mergeOutcomes(latest.filterNotNull(), filter, finished.count { !it })
        }

        suspend fun onComplete(index: Int): SearchOutcome? = gate.withLock {
            finished[index] = true
            val answered = latest.filterNotNull()
            if (answered.isEmpty()) null else mergeOutcomes(answered, filter, finished.count { !it })
        }
    }

    private fun mergeOutcomes(
        outcomes: List<SearchOutcome>,
        filter: FuzzyQuery,
        pendingBranches: Int,
    ): SearchOutcome {
        val successes = outcomes.filterIsInstance<SearchOutcome.Success>()
        if (successes.isEmpty()) {
            return outcomes.filterIsInstance<SearchOutcome.Failure>().firstOrNull()
                ?: SearchOutcome.Success(Page.last(emptyList()))
        }
        val merged = linkedMapOf<String, SearchHit>()
        successes.forEach { success ->
            success.page.items.forEach { hit -> merged.putIfAbsent(hit.dedupKey(), hit) }
        }
        val raw = merged.values.toList()
        val kept = raw.filter { it.matchesQuery(filter) }
        val waiting = successes.flatMap { it.stillWaitingFor }.distinct()
        val final = waiting.isEmpty() && pendingBranches == 0
        val existingNotes = successes.flatMap { it.notes }.distinct()
        val notes = extraFilterNotes(raw.size, kept.size, final, existingNotes)
        return SearchOutcome.Success(Page.last(kept), stillWaitingFor = waiting, notes = notes)
    }
}
