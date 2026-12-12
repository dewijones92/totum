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

/** The [changes] that bring the stored rows to [wanted], and what the table holds once they are written. */
internal class QueuePlan(
    val changes: QueueChanges,
    private val wanted: List<QueueEntity>,
    private val storedRowIds: LongArray,
    val respacedBecause: String? = null,
) {
    fun afterwards(insertedRowIds: List<Long>): List<QueueEntity> {
        var next = 0
        return wanted.mapIndexed { index, row ->
            row.copy(rowId = if (storedRowIds[index] == NOT_STORED) insertedRowIds[next++] else storedRowIds[index])
        }
    }

    companion object {
        const val NOT_STORED = 0L
    }
}

/**
 * Pairs each wanted row with a stored row of the same item (the first unused one, in order, so an item queued
 * twice stays in step), keeps that row's id, and writes only what differs. The table that results is exactly
 * [wanted], positions included: the one a wholesale replace would leave. Only the work differs.
 */
internal object QueueRowDiff {

    fun plan(stored: List<QueueEntity>, wanted: List<QueueEntity>): QueuePlan {
        val pool = HashMap<String, ArrayDeque<QueueEntity>>()
        stored.forEach { pool.getOrPut(it.itemId) { ArrayDeque() }.addLast(it) }
        val matched = HashSet<Long>()
        val moves = mutableListOf<RowMove>()
        val updates = mutableListOf<QueueEntity>()
        val inserts = mutableListOf<QueueEntity>()
        val rowIds = LongArray(wanted.size)
        var unchanged = 0
        wanted.forEachIndexed { index, row ->
            val old = pool[row.itemId]?.removeFirstOrNull()
            if (old == null) {
                inserts += row
                return@forEachIndexed
            }
            matched += old.rowId
            rowIds[index] = old.rowId
            val aligned = row.copy(rowId = old.rowId)
            when {
                aligned == old -> unchanged++
                aligned.copy(position = old.position) == old -> moves += RowMove(old.rowId, row.position)
                else -> updates += aligned
            }
        }
        val deletes = stored.filter { it.rowId !in matched }
        return QueuePlan(QueueChanges(deletes, moves, updates, inserts, unchanged), wanted, rowIds)
    }
}
