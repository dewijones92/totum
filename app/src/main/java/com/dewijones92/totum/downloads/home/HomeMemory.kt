package com.dewijones92.totum.downloads.home

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.home.HomeJob
import com.dewijones92.totum.data.home.InMemoryLastHeard
import com.dewijones92.totum.data.home.InMemoryOutbox
import com.dewijones92.totum.data.home.LastHeardJobs
import com.dewijones92.totum.data.home.LastHeardStore
import com.dewijones92.totum.data.home.OutboxStore
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

class HomeMemory(
    val lastHeard: LastHeardStore = InMemoryLastHeard(),
    val clock: () -> Long = System::currentTimeMillis,
    val io: CoroutineContext = EmptyCoroutineContext,
    val outbox: OutboxStore = InMemoryOutbox(),
)

internal class LastHeardSaver(private val memory: HomeMemory, private val everyMs: Long = SAVE_EVERY_MS) {
    private val lock = Mutex()
    private var shape = ""
    private var savedAtMs = 0L
    private var latest: LastHeardJobs? = null
    private var unsaved = false

    suspend fun heard(jobs: Collection<HomeJob>) = lock.withLock {
        val now = memory.clock()
        val read = LastHeardJobs(now, jobs.toList())
        latest = read
        val nowShape = jobs.joinToString { "${it.id}=${it.state.name}${it.retry?.attempt ?: ""}" }
        val changed = nowShape != shape
        if (!changed && now - savedAtMs < everyMs) {
            unsaved = true
            return@withLock
        }
        write(read, if (changed) "the list changed" else "${(now - savedAtMs) / MS_PER_SECOND}s since the last save")
        shape = nowShape
    }

    suspend fun flush(why: String) = lock.withLock {
        val read = latest
        if (read != null && unsaved) write(read, why)
    }

    private suspend fun write(read: LastHeardJobs, why: String) {
        try {
            withContext(memory.io) { memory.lastHeard.save(read) }
            savedAtMs = memory.clock()
            unsaved = false
            Diag.log("home", "dewidebug saved what home said at ${read.atEpochMs}: ${read.jobs.size} job(s) ($why)")
        } catch (failure: IOException) {
            Diag.warn("home", "dewidebug could not save what home said ($why); carrying on without it", failure)
        }
    }

    private companion object {
        const val SAVE_EVERY_MS = 60_000L
        const val MS_PER_SECOND = 1_000L
    }
}
