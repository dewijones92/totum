package com.dewijones92.totum.database

import com.dewijones92.totum.common.Diag
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.shareIn
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * The downloads table, read once for everybody who watches it.
 *
 * Every collection begins with a read of its own, so `.first()` straight after a write sees that write.
 * After that it follows the one shared read per change. Reads are numbered as they begin, and a collector
 * drops a shared read that began before the last one it was given, so a list never goes back in time. Nothing
 * is lost by that: a write the dropped read saw and the newer one did not is followed by a read of its own.
 */
internal class SharedDownloadRows(private val dao: DownloadDao, scope: CoroutineScope) {

    private sealed interface Read {
        val number: Long

        class Rows(override val number: Long, val rows: List<DownloadEntity>) : Read
        class Failed(override val number: Long, val cause: Throwable) : Read
    }

    private val begun = AtomicLong()
    private val sharedReads = AtomicLong()
    private val watching = AtomicInteger()

    private val shared: SharedFlow<Read> = dao.changes()
        .conflate()
        .map<Int, Read> { read().also { counted() } }
        .retryWhen { cause, _ ->
            emit(Read.Failed(begun.incrementAndGet(), cause))
            delay(RETRY_AFTER_MS)
            true
        }
        .conflate()
        .shareIn(scope, SharingStarted.WhileSubscribed(), replay = 1)

    fun observe(): Flow<List<DownloadEntity>> = flow {
        val own = read()
        emit(own.rows)
        watching.incrementAndGet()
        try {
            shared.collect { next ->
                if (next.number < own.number) return@collect
                when (next) {
                    is Read.Rows -> emit(next.rows)
                    is Read.Failed -> throw next.cause
                }
            }
        } finally {
            watching.decrementAndGet()
        }
    }

    private suspend fun read(): Read.Rows = Read.Rows(begun.incrementAndGet(), dao.all())

    private fun counted() {
        val times = sharedReads.incrementAndGet()
        if (times % READS_PER_LOG != 0L) return
        Diag.log(
            "download",
            "the downloads table was read $times time(s) for its changes, for ${watching.get()} watcher(s) at once, " +
                "and ${begun.get() - times} time(s) for a first look",
        )
    }

    private companion object {
        const val RETRY_AFTER_MS = 1_000L
        const val READS_PER_LOG = 1_000L
    }
}
