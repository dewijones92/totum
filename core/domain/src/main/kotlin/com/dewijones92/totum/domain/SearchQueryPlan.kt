package com.dewijones92.totum.domain

/**
 * How a user's [FuzzyQuery] is sent to remote search catalogues (torrents, YouTube, podcasts, Jellyfin).
 *
 * Plain queries go untouched so existing behaviour and request counts never change. Queries with operators
 * (`OR`, `|`, `-exclude`, `"phrase"`, `(…)`, `<5gb`) send clean remote query(ies) without operator syntax
 * and filter the returned hits locally with the full [FuzzyQuery].
 */
public sealed interface SearchQueryPlan {

    /** No operators used: send [query] verbatim and do not filter remote hits locally. */
    public data class PassThrough(public val query: String) : SearchQueryPlan

    /**
     * Operator query: send each string in [remoteQueries] to the remote catalogue, merge and deduplicate,
     * then keep only hits matching [filter].
     *
     * [remoteQueries] is empty when the query contains only exclusions or size filters and no positive
     * remote search words.
     */
    public data class Planned(
        public val remoteQueries: List<String>,
        public val filter: FuzzyQuery,
        public val totalBranches: Int = remoteQueries.size,
    ) : SearchQueryPlan

    public companion object {
        public const val DEFAULT_MAX_BRANCHES: Int = 3
    }
}

internal object SearchQueryPlanner {

    fun plan(query: FuzzyQuery, maxBranches: Int): SearchQueryPlan {
        val expr = query.expr
        if (expr == null || !query.hasOperators) {
            return SearchQueryPlan.PassThrough(query.raw.trim())
        }
        val cap = maxBranches.coerceAtLeast(1)
        val factors = if (expr is QueryExpr.And) expr.parts else listOf(expr)
        val baseWords = factors.flatMap(::requiredPositiveWords)
        val orGroups = factors.filterIsInstance<QueryExpr.Or>()

        if (orGroups.isEmpty() || hasDistinctiveBase(baseWords)) {
            val remote = baseWords.joinToString(" ").trim()
            val queries = if (remote.isEmpty()) emptyList() else listOf(remote)
            return SearchQueryPlan.Planned(queries, query)
        }

        val expanded = expandBranches(orGroups.first(), baseWords)
        return SearchQueryPlan.Planned(
            remoteQueries = expanded.take(cap),
            filter = query,
            totalBranches = expanded.size,
        )
    }

    private fun requiredPositiveWords(expr: QueryExpr): List<String> = when (expr) {
        is QueryExpr.Term -> listOf(expr.token)
        is QueryExpr.Phrase -> expr.words
        is QueryExpr.And -> expr.parts.flatMap(::requiredPositiveWords)
        is QueryExpr.Not, is QueryExpr.Size, is QueryExpr.Or -> emptyList()
    }

    private fun hasDistinctiveBase(words: List<String>): Boolean =
        words.any { word -> !word.all(Char::isDigit) && !MediaSynonyms.isQualifier(word) }

    private fun expandBranches(or: QueryExpr.Or, sharedBase: List<String>): List<String> =
        or.branches
            .flatMap(::branchWordLists)
            .map { branchWords -> (branchWords + sharedBase).joinToString(" ").trim() }
            .filter { it.isNotEmpty() }
            .distinct()

    private fun branchWordLists(expr: QueryExpr): List<List<String>> = when (expr) {
        is QueryExpr.Term -> listOf(listOf(expr.token))
        is QueryExpr.Phrase -> listOf(expr.words)
        is QueryExpr.Or -> expr.branches.flatMap(::branchWordLists)
        is QueryExpr.And -> {
            val required = expr.parts.flatMap(::requiredPositiveWords)
            if (required.isNotEmpty()) {
                listOf(required)
            } else {
                expr.parts.filterIsInstance<QueryExpr.Or>().firstOrNull()?.let(::branchWordLists).orEmpty()
            }
        }
        is QueryExpr.Not, is QueryExpr.Size -> emptyList()
    }
}
