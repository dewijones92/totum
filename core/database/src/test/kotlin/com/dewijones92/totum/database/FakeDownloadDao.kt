package com.dewijones92.totum.database

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.util.concurrent.atomic.AtomicInteger

/** An in-memory `downloads` table that counts every read of the whole table. */
internal class FakeDownloadDao : DownloadDao {
    private class Table(val version: Int, val rows: Map<String, DownloadEntity>)

    private val table = MutableStateFlow(Table(0, emptyMap()))

    val wholeReads = AtomicInteger()

    @Volatile
    var holdNextRead: CompletableDeferred<Unit>? = null

    @Volatile
    var held: CompletableDeferred<Unit> = CompletableDeferred()

    @Volatile
    var failNextRead: Exception? = null

    override fun changes(): Flow<Int> = table.map { it.rows.size }

    override suspend fun all(): List<DownloadEntity> {
        wholeReads.incrementAndGet()
        failNextRead?.let {
            failNextRead = null
            throw it
        }
        val rows = table.value.rows.values.toList()
        holdNextRead?.let { gate ->
            holdNextRead = null
            held.complete(Unit)
            gate.await()
        }
        return rows
    }

    override suspend fun get(id: String): DownloadEntity? = table.value.rows[id]

    override suspend fun upsert(entity: DownloadEntity) = write { it + (entity.itemId to entity) }

    override suspend fun noteOpened(id: String, at: Long): Int {
        val row = get(id) ?: return 0
        upsert(row.copy(openedAtEpochMs = at))
        return 1
    }

    override suspend fun setSkipSegments(id: String, segments: String) {
        get(id)?.let { upsert(it.copy(skipSegments = segments)) }
    }

    override suspend fun delete(id: String) = write { it - id }

    @Synchronized
    private fun write(edit: (Map<String, DownloadEntity>) -> Map<String, DownloadEntity>) {
        table.value = Table(table.value.version + 1, edit(table.value.rows))
    }
}
