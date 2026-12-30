package com.dewijones92.totum.domain

/**
 * Privacy-safe structural summary of a parsed [FuzzyQuery].
 *
 * Counts only operators and terms — never raw search words — so it is safe to write into shareable
 * diagnostics logs.
 */
public data class QueryShape(
    public val terms: Int,
    public val phrases: Int,
    public val orGroups: Int,
    public val exclusions: Int,
    public val sizeFilters: Int,
    public val grouped: Boolean,
) {
    public val hasOperators: Boolean
        get() = grouped || listOf(phrases, orGroups, exclusions, sizeFilters).any { it > 0 }

    public fun describe(): String = buildList {
        add("terms=$terms")
        if (phrases > 0) add("phrases=$phrases")
        if (orGroups > 0) add("or=$orGroups")
        if (exclusions > 0) add("exclude=$exclusions")
        if (sizeFilters > 0) add("size=$sizeFilters")
        if (grouped) add("grouped=true")
    }.joinToString(" ")
}

public class FuzzyQuery internal constructor(
    internal val raw: String,
    internal val expr: QueryExpr?,
    public val shape: QueryShape,
) {
    public val hasTerms: Boolean get() = expr != null
    public val hasOperators: Boolean get() = expr != null && shape.hasOperators

    public fun describeShape(): String = shape.describe()

    public fun remotePlan(maxBranches: Int = SearchQueryPlan.DEFAULT_MAX_BRANCHES): SearchQueryPlan =
        SearchQueryPlanner.plan(this, maxBranches)
}

internal enum class SizeOp { LT, LTE, GT, GTE }

internal sealed interface QueryExpr {
    data class Term(val token: String) : QueryExpr
    data class Phrase(val words: List<String>) : QueryExpr
    data class Size(val op: SizeOp, val bytes: Long) : QueryExpr
    data class Not(val inner: QueryExpr) : QueryExpr
    data class And(val parts: List<QueryExpr>) : QueryExpr
    data class Or(val branches: List<QueryExpr>) : QueryExpr
}

internal sealed interface QueryToken {
    data object LParen : QueryToken
    data object RParen : QueryToken
    data object Pipe : QueryToken
    data object OrWord : QueryToken
    data object Not : QueryToken
    data class Phrase(val words: List<String>) : QueryToken
    data class Size(val op: SizeOp, val bytes: Long) : QueryToken
    data class Chunk(val words: List<String>) : QueryToken
}

internal object QueryParserEntry {

    fun parse(raw: String): FuzzyQuery {
        val tokens = QueryLexer.lex(raw)
        val parser = QueryParser(tokens)
        val expr = parser.parse()
        val shape = expr?.let { countShape(it, parser.usedParens) } ?: EMPTY_SHAPE
        return FuzzyQuery(raw, expr, shape)
    }

    private fun countShape(root: QueryExpr, grouped: Boolean): QueryShape {
        var terms = 0
        var phrases = 0
        var orGroups = 0
        var exclusions = 0
        var sizeFilters = 0

        fun walk(node: QueryExpr) {
            when (node) {
                is QueryExpr.Term -> terms++
                is QueryExpr.Phrase -> phrases++
                is QueryExpr.Size -> sizeFilters++
                is QueryExpr.Not -> {
                    exclusions++
                    walk(node.inner)
                }
                is QueryExpr.And -> node.parts.forEach(::walk)
                is QueryExpr.Or -> {
                    orGroups++
                    node.branches.forEach(::walk)
                }
            }
        }
        walk(root)
        return QueryShape(terms, phrases, orGroups, exclusions, sizeFilters, grouped)
    }

    private val EMPTY_SHAPE = QueryShape(0, 0, 0, 0, 0, grouped = false)
}
