package com.dewijones92.totum.cli.serve.family

import com.dewijones92.totum.data.family.Piece

internal fun List<String>.size(): Long = sumOf { it.length.toLong() }

/** Letters that come in more than one request. Half a letter is given to nobody, and is gone after half a minute. */
internal class LetterDrafts(private val clock: () -> Long) {
    private class Draft(of: Int, val since: Long) {
        val pieces = arrayOfNulls<List<String>>(of)
    }

    private val drafts = LinkedHashMap<String, Draft>()

    /** The whole letter once its last piece is there, whatever the order they came in. Null until then. */
    fun whole(from: String, piece: Piece?, parts: List<String>): List<String>? {
        forgetOld()
        if (piece == null) return parts
        if (piece.of !in 1..MOST_PIECES || piece.index !in 0 until piece.of) return null
        val key = "$from/${piece.letter}"
        val draft = drafts.getOrPut(key) { Draft(piece.of, clock()) }
        while (drafts.size > MOST_DRAFTS) drafts.remove(drafts.keys.first())
        if (draft.pieces.size != piece.of) return null
        draft.pieces[piece.index] = parts
        if (draft.pieces.any { it == null }) return null
        drafts.remove(key)
        return draft.pieces.filterNotNull().flatten()
    }

    fun size(): Long = drafts.values.sumOf { draft -> draft.pieces.filterNotNull().sumOf { it.size() } }

    private fun forgetOld() {
        val now = clock()
        drafts.values.removeAll { now - it.since >= KEPT_FOR_MS }
    }

    private companion object {
        const val MOST_PIECES = 16
        const val MOST_DRAFTS = 16
        const val KEPT_FOR_MS = 30_000L
    }
}
