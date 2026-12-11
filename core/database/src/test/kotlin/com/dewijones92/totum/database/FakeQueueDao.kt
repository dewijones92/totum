package com.dewijones92.totum.database

import java.io.IOException

/** An in-memory `queue_items` table that counts every row it is asked to write. */
internal class FakeQueueDao(initial: List<QueueEntity> = emptyList()) : QueueDao {
    private var lastRowId = 0L
    val rows = mutableListOf<QueueEntity>()

    var replaceAllCalls = 0
    var applyChangesCalls = 0
    var rowsInserted = 0
    var rowsUpdated = 0
    var rowsMoved = 0
    var rowsDeleted = 0
    var failAll = false
    var failNextWrite = false
    var afterRead: (suspend () -> Unit)? = null

    val rowsWritten: Int get() = rowsInserted + rowsUpdated + rowsMoved + rowsDeleted

    init {
        initial.forEach { row ->
            val id = if (row.rowId == 0L) ++lastRowId else row.rowId.also { lastRowId = maxOf(lastRowId, it) }
            rows += row.copy(rowId = id)
        }
    }

    fun resetCounters() {
        replaceAllCalls = 0
        applyChangesCalls = 0
        rowsInserted = 0
        rowsUpdated = 0
        rowsMoved = 0
        rowsDeleted = 0
    }

    fun table(): List<QueueEntity> = rows.sortedWith(compareBy({ it.position }, { it.rowId }))

    override suspend fun all(): List<QueueEntity> {
        if (failAll) throw IOException("sqlite busy")
        val read = table()
        afterRead?.invoke()
        return read
    }

    override suspend fun replaceAll(entries: List<QueueEntity>): List<Long> {
        replaceAllCalls++
        failIfAsked()
        return super.replaceAll(entries)
    }

    override suspend fun applyChanges(changes: QueueChanges): List<Long> {
        applyChangesCalls++
        failIfAsked()
        return super.applyChanges(changes)
    }

    private fun failIfAsked() {
        if (failNextWrite) {
            failNextWrite = false
            throw IOException("disk full")
        }
    }

    override suspend fun deleteAll() {
        rowsDeleted += rows.size
        rows.clear()
    }

    override suspend fun insertAll(entries: List<QueueEntity>): List<Long> {
        rowsInserted += entries.size
        return entries.map { entry ->
            val id = if (entry.rowId == 0L) ++lastRowId else entry.rowId
            rows += entry.copy(rowId = id)
            id
        }
    }

    override suspend fun deleteRows(rows: List<QueueEntity>) {
        rowsDeleted += rows.size
        val gone = rows.mapTo(HashSet()) { it.rowId }
        this.rows.removeAll { it.rowId in gone }
    }

    override suspend fun updateRows(rows: List<QueueEntity>) {
        rowsUpdated += rows.size
        rows.forEach { row -> this.rows[this.rows.indexOfFirst { it.rowId == row.rowId }] = row }
    }

    override suspend fun setPosition(rowId: Long, position: Long) {
        rowsMoved++
        val at = rows.indexOfFirst { it.rowId == rowId }
        rows[at] = rows[at].copy(position = position)
    }
}
