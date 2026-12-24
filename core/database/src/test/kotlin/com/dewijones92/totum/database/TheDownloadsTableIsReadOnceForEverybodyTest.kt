package com.dewijones92.totum.database

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.DownloadedMedia
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.SourceId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.Collections
import java.util.concurrent.atomic.AtomicReference

class TheDownloadsTableIsReadOnceForEverybodyTest {

    private val dao = FakeDownloadDao()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val store = RoomDownloadStore(dao, scope)

    @After
    fun stop() = scope.cancel()

    private fun item(n: Int) = PlayableItem(
        MediaItem(
            id = MediaItemId("ep-$n"),
            sourceId = SourceId("feed"),
            title = "Episode $n",
            publishedAt = null,
            duration = null,
            mediaUrl = HttpUrl.of("https://cdn.example.com/$n.mp3"),
        ),
        PlayHandle.Podcast(),
    )

    private suspend fun progress(n: Int, bytes: Long) =
        store.put(item(n), DownloadState.Downloading(bytes, WHOLE), audioOnly = true)

    private suspend fun finish(n: Int) =
        store.put(item(n), DownloadState.Downloaded("/data/$n.media", audioOnly = true), audioOnly = true)

    private fun <T> Flow<T>.seen(): AtomicReference<T?> {
        val last = AtomicReference<T?>()
        scope.launch { collect { last.set(it) } }
        return last
    }

    private suspend fun until(what: String, met: () -> Boolean) {
        try {
            withTimeout(WAIT_MS) { while (!met()) delay(1) }
        } catch (late: TimeoutCancellationException) {
            throw AssertionError("still waiting for: $what", late)
        }
    }

    @Test
    fun `ten collectors cost one read of the table for a write, not ten`() = runBlocking {
        progress(1, 0)
        val states = List(5) { store.observeAll().seen() }
        val records = List(5) { store.observeRecords().seen() }
        until("everybody's first look") { states.all { it.get() != null } && records.all { it.get() != null } }
        progress(1, 1)
        until("everybody following") {
            states.all { it.get()?.get(item(1).item.id) == DownloadState.Downloading(1, WHOLE) } &&
                records.all { it.get()?.single()?.state == DownloadState.Downloading(1, WHOLE) }
        }
        val before = dao.wholeReads.get()

        (2..21L).forEach { bytes ->
            progress(1, bytes)
            val now = DownloadState.Downloading(bytes, WHOLE)
            until("everybody at $bytes") {
                states.all { it.get()?.get(item(1).item.id) == now } && records.all { it.get()?.single()?.state == now }
            }
        }

        val reads = dao.wholeReads.get() - before
        assertTrue("$reads reads for 20 writes seen by 10 collectors", reads in 1..LIMIT_FOR_20_WRITES)
    }

    @Test
    fun `a first look straight after a write sees that write, while others watch`() = runBlocking {
        val watched = store.observeAll().seen()
        until("the watcher") { watched.get() != null }

        repeat(200) { n ->
            finish(n)
            assertEquals(
                "write $n is in the states",
                DownloadState.Downloaded("/data/$n.media", audioOnly = true),
                store.observeAll().first()[item(n).item.id],
            )
            assertEquals("write $n is in the finished list", n + 1, store.observeDownloaded().first().size)
            assertEquals("write $n is in the records", n + 1, store.observeRecords().first().size)
        }
        store.remove(item(0).item.id)
        assertTrue("a delete is seen too", item(0).item.id !in store.observeAll().first())
    }

    @Test
    fun `a read that began before a newer look never takes a collector back in time`() = runBlocking {
        progress(1, 1)
        val watcher = store.observeAll().seen()
        until("the watcher") { watcher.get() != null }
        progress(1, 2)
        until("the watcher following") { watcher.get()?.get(item(1).item.id) == DownloadState.Downloading(2, WHOLE) }

        val gate = CompletableDeferred<Unit>()
        dao.held = CompletableDeferred()
        dao.holdNextRead = gate
        progress(1, 3)
        withTimeout(WAIT_MS) { dao.held.await() }
        finish(1)
        val late = Collections.synchronizedList(mutableListOf<DownloadState?>())
        scope.launch { store.observeAll().collect { late += it[item(1).item.id] } }
        until("the late collector's own look") { late.isNotEmpty() }
        gate.complete(Unit)
        finish(2)
        until("the watcher catching up") { watcher.get()?.size == 2 }

        val finished = DownloadState.Downloaded("/data/1.media", audioOnly = true)
        assertTrue("the late collector saw $late", late.all { it == finished })
    }

    @Test
    fun `the finished list is not sent again for another download's progress`() = runBlocking {
        finish(1)
        val sent = Collections.synchronizedList(mutableListOf<List<DownloadedMedia>>())
        scope.launch { store.observeDownloaded().collect { sent += it } }
        val states = store.observeAll().seen()
        until("both watching") { sent.isNotEmpty() && states.get() != null }

        (1..20L).forEach { bytes ->
            progress(2, bytes)
            until("the tick at $bytes") {
                states.get()?.get(item(2).item.id) == DownloadState.Downloading(bytes, WHOLE)
            }
        }
        finish(2)
        until("the second file") { sent.last().size == 2 }

        assertEquals(listOf(1, 2), sent.map { it.size })
    }

    @Test
    fun `a failed read reaches the collectors, and the next ones are served`() = runBlocking {
        val failure = CompletableDeferred<Throwable?>()
        val watcher = scope.launch {
            failure.complete(runCatching { store.observeAll().collect { progressSeen.set(it.size) } }.exceptionOrNull())
        }
        until("the watcher") { progressSeen.get() == 0 }
        finish(1)
        until("the watcher following") { progressSeen.get() == 1 }
        dao.failNextRead = IOException("disk")
        finish(2)
        assertTrue(withTimeout(WAIT_MS) { failure.await() } is IOException)
        watcher.join()

        val next = store.observeAll().seen()
        until("a new watcher") { next.get()?.size == 2 }
        finish(3)
        until("the new watcher following") { next.get()?.size == 3 }
    }

    private val progressSeen = AtomicReference<Int?>()

    private companion object {
        const val WHOLE = 1_000L
        const val LIMIT_FOR_20_WRITES = 22
        const val WAIT_MS = 10_000L
    }
}
