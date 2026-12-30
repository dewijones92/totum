package com.dewijones92.totum.domain

internal class QueryParser(private val tokens: List<QueryToken>) {
    private var at = 0
    var usedParens: Boolean = false
        private set

    fun parse(): QueryExpr? {
        val parts = mutableListOf<QueryExpr>()
        while (at < tokens.size) {
            when (peek()) {
                QueryToken.RParen, QueryToken.OrWord, QueryToken.Pipe -> at++
                else -> parseTightOr()?.let { parts += it }
            }
        }
        return combineAnd(parts)
    }

    private fun parseTightOr(): QueryExpr? {
        val first = parseUnary() ?: return null
        val branches = mutableListOf(first)
        while (peek() == QueryToken.OrWord || peek() == QueryToken.Pipe) {
            while (peek() == QueryToken.OrWord || peek() == QueryToken.Pipe) at++
            if (peek() == null || peek() == QueryToken.RParen) break
            parseUnary()?.let { branches += it }
        }
        return combineOr(branches)
    }

    private fun parseParenGroup(): QueryExpr? {
        val branches = mutableListOf<QueryExpr>()
        while (at < tokens.size && peek() != QueryToken.RParen) {
            if (peek() == QueryToken.OrWord) {
                at++
                continue
            }
            parseParenBranch()?.let { branches += it }
            if (peek() == QueryToken.OrWord) at++
        }
        return combineOr(branches)
    }

    private fun parseParenBranch(): QueryExpr? {
        val parts = mutableListOf<QueryExpr>()
        while (at < tokens.size && peek() != QueryToken.RParen && peek() != QueryToken.OrWord) {
            if (peek() == QueryToken.Pipe) {
                at++
                continue
            }
            parsePipeOr()?.let { parts += it }
        }
        return combineAnd(parts)
    }

    private fun parsePipeOr(): QueryExpr? {
        val first = parseUnary() ?: return null
        val branches = mutableListOf(first)
        while (peek() == QueryToken.Pipe) {
            while (peek() == QueryToken.Pipe) at++
            if (peek() == null || peek() == QueryToken.RParen || peek() == QueryToken.OrWord) break
            parseUnary()?.let { branches += it }
        }
        return combineOr(branches)
    }

    private fun parseUnary(): QueryExpr? {
        if (peek() == QueryToken.Not) {
            at++
            val inner = parsePrimary() ?: return null
            return QueryExpr.Not(inner)
        }
        return parsePrimary()
    }

    private fun parsePrimary(): QueryExpr? = when (val token = peek()) {
        QueryToken.LParen -> {
            at++
            usedParens = true
            val inner = parseParenGroup()
            if (peek() == QueryToken.RParen) at++
            inner
        }
        is QueryToken.Phrase -> {
            at++
            QueryExpr.Phrase(token.words)
        }
        is QueryToken.Size -> {
            at++
            QueryExpr.Size(token.op, token.bytes)
        }
        is QueryToken.Chunk -> {
            at++
            if (token.words.size == 1) {
                QueryExpr.Term(token.words[0])
            } else {
                QueryExpr.And(token.words.map(QueryExpr::Term))
            }
        }
        else -> null
    }

    private fun peek(): QueryToken? = tokens.getOrNull(at)

    private fun combineAnd(parts: List<QueryExpr>): QueryExpr? {
        val flat = parts.flatMap { if (it is QueryExpr.And) it.parts else listOf(it) }
        return when (flat.size) {
            0 -> null
            1 -> flat[0]
            else -> QueryExpr.And(flat)
        }
    }

    private fun combineOr(branches: List<QueryExpr>): QueryExpr? {
        val flat = branches.flatMap { if (it is QueryExpr.Or) it.branches else listOf(it) }
        return when (flat.size) {
            0 -> null
            1 -> flat[0]
            else -> QueryExpr.Or(flat)
        }
    }
}
