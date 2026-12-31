package com.dewijones92.totum.data.search

import com.dewijones92.totum.common.Page
import com.dewijones92.totum.common.PageToken
import com.dewijones92.totum.domain.SearchQueryPlan
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.ProducerScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val WAITING_MORE_RESULTS: String = "more results"

internal fun waitingForBranches(existing: List<String>, pendingBranches: Int): List<String> {
    val distinct = existing.distinct()
    return if (pendingBranches > 0 && distinct.isEmpty()) listOf(WAITING_MORE_RESULTS) else distinct
}

internal suspend fun <T : Any> searchPlannedBranches(
    plan: SearchQueryPlan.Planned,
    single: suspend (String) -> SearchOutcome,
    fetchBranch: suspend (String) -> T,
    merge: (List<T>, Int) -> SearchOutcome,
    after: PageToken? = null,
): SearchOutcome {
    if (plan.remoteQueries.isEmpty()) return SearchOutcome.Success(Page.last(emptyList()))
    if (plan.remoteQueries.size == 1) return single(plan.remoteQueries.single())
    if (after != null) return SearchOutcome.Success(Page.last(emptyList()))
    val outcomes = coroutineScope {
        plan.remoteQueries.map { branch -> async { fetchBranch(branch) } }.awaitAll()
    }
    return merge(outcomes, 0)
}

internal fun <T : Any> updatesPlannedBranches(
    plan: SearchQueryPlan.Planned,
    single: (String) -> Flow<SearchOutcome>,
    updatesBranch: (String) -> Flow<T>,
    merge: (List<T>, Int) -> SearchOutcome,
): Flow<SearchOutcome> {
    if (plan.remoteQueries.isEmpty()) return flowOf(SearchOutcome.Success(Page.last(emptyList())))
    if (plan.remoteQueries.size == 1) return single(plan.remoteQueries.single())
    return channelFlow {
        val state = BranchMergeState(plan.remoteQueries.size, this, merge)
        plan.remoteQueries.forEachIndexed { index, branch ->
            launch {
                updatesBranch(branch).collect { outcome -> state.onUpdate(index, outcome) }
                state.onComplete(index)
            }
        }
    }
}

internal class BranchMergeState<T : Any>(
    count: Int,
    private val out: ProducerScope<SearchOutcome>,
    private val merge: (List<T>, Int) -> SearchOutcome,
) {
    private val gate = Mutex()
    private val latest = MutableList<T?>(count) { null }
    private val finished = BooleanArray(count)

    suspend fun onUpdate(index: Int, outcome: T) = gate.withLock {
        latest[index] = outcome
        out.send(merge(latest.filterNotNull(), finished.count { !it }))
    }

    suspend fun onComplete(index: Int) = gate.withLock {
        finished[index] = true
        val answered = latest.filterNotNull()
        if (answered.isNotEmpty()) {
            out.send(merge(answered, finished.count { !it }))
        }
    }
}
