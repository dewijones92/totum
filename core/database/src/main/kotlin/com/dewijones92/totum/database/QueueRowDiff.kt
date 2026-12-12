package com.dewijones92.totum.database

public data class RowMove(public val rowId: Long, public val position: Long)

/**
 * What a save has to write so the table ends up as the queue says. [moves] are rows whose only change is
 * their position; [updates] changed something else too.
 */
public data class QueueChanges(
    public val deletes: List<QueueEntity>,
    public val moves: List<RowMove>,
    public val updates: List<QueueEntity>,
    public val inserts: List<QueueEntity>,
    public val unchanged: Int,
) {
    public val written: Int get() = deletes.size + moves.size + updates.size + inserts.size
}

/** The [changes] that bring the stored rows to the wanted queue, and what the table holds once they are written. */
internal class QueuePlan(
    val changes: QueueChanges,
    private val afterwardsRows: List<QueueEntity>,
    val positionsKept: Int,
    val positionsGivenNew: Int,
    val respacedBecause: String? = null,
) {
    fun afterwards(insertedRowIds: List<Long>): List<QueueEntity> {
        var next = 0
        return afterwardsRows.map { row ->
            if (row.rowId == NOT_STORED) row.copy(rowId = insertedRowIds[next++]) else row
        }
    }

    companion object {
        const val NOT_STORED = 0L
    }
}

internal object QueuePositions {
    const val STRIDE = 1L shl 40
    const val LIMIT = 1L shl 61
}

/**
 * Pairs each wanted row with a stored row of the same item (the first unused one, in order, so an item queued
 * twice stays in step), keeps that row's id, and writes only what differs. A position is an order, not an
 * index: a row keeps the position it has while the rows that keep theirs still run in the wanted order, and a
 * row that is new or out of place takes one between its neighbours. Only when a gap has no room is the whole
 * queue spaced out again. Read back in position order, the table is exactly the wanted queue.
 */
internal object QueueRowDiff {

    private const val NO_POSITION = Long.MIN_VALUE

    fun plan(stored: List<QueueEntity>, wanted: List<QueueEntity>): QueuePlan {
        val pool = HashMap<String, ArrayDeque<QueueEntity>>()
        stored.forEach { pool.getOrPut(it.itemId) { ArrayDeque() }.addLast(it) }
        val matched = HashSet<Long>()
        val olds = arrayOfNulls<QueueEntity>(wanted.size)
        wanted.forEachIndexed { index, row ->
            val old = pool[row.itemId]?.removeFirstOrNull() ?: return@forEachIndexed
            matched += old.rowId
            olds[index] = old
        }
        val oldPositions = LongArray(wanted.size) { olds[it]?.position ?: NO_POSITION }
        val keeps = anchors(oldPositions)
        val placed = place(keeps, oldPositions)
        val moves = mutableListOf<RowMove>()
        val updates = mutableListOf<QueueEntity>()
        val inserts = mutableListOf<QueueEntity>()
        val afterwards = ArrayList<QueueEntity>(wanted.size)
        var unchanged = 0
        wanted.forEachIndexed { index, row ->
            val old = olds[index]
            val positioned = row.copy(position = placed.positions[index])
            if (old == null) {
                inserts += positioned.copy(rowId = QueuePlan.NOT_STORED)
                afterwards += positioned.copy(rowId = QueuePlan.NOT_STORED)
                return@forEachIndexed
            }
            val aligned = positioned.copy(rowId = old.rowId)
            afterwards += aligned
            when {
                aligned == old -> unchanged++
                aligned.copy(position = old.position) == old -> moves += RowMove(old.rowId, aligned.position)
                else -> updates += aligned
            }
        }
        val deletes = stored.filter { it.rowId !in matched }
        return QueuePlan(
            QueueChanges(deletes, moves, updates, inserts, unchanged),
            afterwards,
            positionsKept = if (placed.respacedBecause == null) keeps.count { it } else 0,
            positionsGivenNew = if (placed.respacedBecause == null) keeps.count { !it } else wanted.size,
            respacedBecause = placed.respacedBecause,
        )
    }

    private fun anchors(oldPositions: LongArray): BooleanArray {
        val count = oldPositions.size
        val tails = IntArray(count)
        val before = IntArray(count) { -1 }
        var length = 0
        for (index in 0 until count) {
            val position = oldPositions[index]
            if (position == NO_POSITION) continue
            var low = 0
            var high = length
            while (low < high) {
                val mid = (low + high) ushr 1
                if (oldPositions[tails[mid]] < position) low = mid + 1 else high = mid
            }
            before[index] = if (low > 0) tails[low - 1] else -1
            tails[low] = index
            if (low == length) length++
        }
        val keeps = BooleanArray(count)
        var at = if (length > 0) tails[length - 1] else -1
        while (at >= 0) {
            keeps[at] = true
            at = before[at]
        }
        return keeps
    }

    private class Placed(val positions: LongArray, val respacedBecause: String?)

    private fun place(keeps: BooleanArray, oldPositions: LongArray): Placed {
        val positions = LongArray(keeps.size)
        var index = 0
        while (index < keeps.size) {
            if (keeps[index]) {
                positions[index] = oldPositions[index]
                index++
                continue
            }
            var end = index
            while (end < keeps.size && !keeps[end]) end++
            val below = if (index > 0) positions[index - 1] else null
            val above = if (end < keeps.size) oldPositions[end] else null
            val noRoom = fillRun(positions, index, end, below, above)
            if (noRoom != null) return respaced(keeps.size, noRoom)
            index = end
        }
        return Placed(positions, null)
    }

    private fun respaced(count: Int, why: String): Placed =
        Placed(LongArray(count) { it * QueuePositions.STRIDE }, why)

    private fun fillRun(positions: LongArray, from: Int, to: Int, below: Long?, above: Long?): String? {
        val run = to - from
        when {
            below != null && above != null -> {
                val step = (above - below) / (run + 1)
                if (step < 1) return "no room between positions $below and $above for $run row(s)"
                for (offset in 0 until run) positions[from + offset] = below + step * (offset + 1)
            }
            below != null -> {
                if (below + QueuePositions.STRIDE * run > QueuePositions.LIMIT) return "no room after position $below"
                for (offset in 0 until run) positions[from + offset] = below + QueuePositions.STRIDE * (offset + 1)
            }
            above != null -> {
                if (above - QueuePositions.STRIDE * run < -QueuePositions.LIMIT) {
                    return "no room before position $above"
                }
                for (offset in 0 until run) positions[from + offset] = above - QueuePositions.STRIDE * (run - offset)
            }
            else -> for (offset in 0 until run) positions[from + offset] = QueuePositions.STRIDE * offset
        }
        return null
    }
}
