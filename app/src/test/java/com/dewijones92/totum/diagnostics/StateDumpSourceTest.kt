package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.ask.state.AppStateInputs
import com.dewijones92.totum.data.diagnostics.StateDump
import com.dewijones92.totum.data.testing.LargeLibrary
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class StateDumpSourceTest {

    private val logged = mutableListOf<String>()
    private var sinkBefore: Diag.Sink? = null
    private val library = LargeLibrary(scale = 0.02)
    private val inputs = library.inputs()

    private class Memory : BuildMemory {
        @Volatile var low = false
        override fun heapBytes(): Long = 62 * MB
        override fun nativeBytes(): Long = 64 * MB
        override fun allocatedBytes(): Long = 0
        override fun isLow(): Boolean = low
        override fun processorNanos(): Long = System.nanoTime()
    }

    private val memory = Memory()
    private val journal = StateBuildJournal(null)
    private val pauses = mutableListOf<Long>()

    @Before fun start() {
        sinkBefore = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ ->
            if (tag == "diagnostics") synchronized(logged) { logged += message }
        }
    }

    @After fun stop() {
        sinkBefore?.let { Diag.sink = it }
    }

    private fun source(
        onPause: () -> Unit = {},
        preferences: () -> Map<String, Map<String, Any?>> = { emptyMap() },
        given: suspend ((String) -> Unit) -> AppStateInputs = { inputs },
    ) = StateDumpSource(
        inputs = given,
        preferences = preferences,
        installId = { LargeLibrary.INSTALL_ID },
        memory = memory,
        journal = journal,
        owed = { listOf("a.json") },
        work = Dispatchers.Default,
        pause = {
            pauses += it
            onPause()
        },
    )

    @Test
    fun `a build says how long each stage took and the most memory the app held`() = runBlocking {
        val dump = source().gzipped()

        assertNotNull(StateDump.unpack(dump)["state"])
        val said = logged.single { "state dump built in" in it }
        listOf("reading preferences", "rows", "backup", "state", "preferences").forEach { stage ->
            assertTrue(said, Regex("$stage \\d+ms \\(processor \\d+ms").containsMatchIn(said))
        }
        assertTrue(said, "java heap 62 MB before and 62 MB at most" in said)
        assertTrue(said, "native heap 64 MB before and 64 MB at most" in said)
        assertTrue(journal.diagnostics().getValue("stateDump.last").startsWith("✅"))
    }

    @Test
    fun `a build waits while Android says memory is low, then goes ahead`() = runBlocking {
        memory.low = true

        source(onPause = { if (pauses.size == 2) memory.low = false }).gzipped()

        assertEquals(listOf(5_000L, 5_000L), pauses)
        assertTrue(logged.any { "memory is low; the state build waits" in it })
    }

    @Test
    fun `memory that stays low means no build is begun`() = runBlocking {
        memory.low = true
        var read = false

        val failure = runCatching {
            source(given = {
                read = true
                inputs
            }).gzipped()
        }.exceptionOrNull()

        assertTrue(failure.toString(), failure is MemoryIsLow)
        assertEquals(30_000L, pauses.sum())
        assertEquals(false, read)
        assertEquals("▫️ none built yet", journal.diagnostics()["stateDump.last"])
    }

    @Test
    fun `memory that runs low during a build stops it part-way and is not called unfinished`() = runBlocking {
        val failure = runCatching {
            source(given = {
                memory.low = true
                inputs
            }).gzipped()
        }.exceptionOrNull()

        assertTrue(failure.toString(), failure is MemoryIsLow)
        assertTrue(
            logged.toString(),
            logged.any { "state dump not built: stopped at the stage \"reading preferences\"" in it },
        )
        assertTrue(journal.diagnostics().getValue("stateDump.last").startsWith("⏹️"))
    }

    @Test
    fun `a build nobody wants any more stops part-way`() = runBlocking {
        val reading = CompletableDeferred<Unit>()
        val goOn = CompletableDeferred<Unit>()
        val asked = async(Dispatchers.Default) {
            source(given = {
                reading.complete(Unit)
                goOn.await()
                inputs
            }).gzipped()
        }
        reading.await()
        asked.cancel()
        goOn.complete(Unit)

        assertTrue(runCatching { asked.await() }.exceptionOrNull() is CancellationException)
        asked.join()
        assertTrue(
            logged.toString(),
            logged.any { "state dump not built: stopped at the stage \"reading preferences\"" in it },
        )
    }

    @Test
    fun `a build that got to its end is returned even when it was given up in its last moment`() = runBlocking {
        var kept: ByteArray? = null
        val source = StateDumpSource(
            inputs = { inputs },
            preferences = { emptyMap() },
            installId = { LargeLibrary.INSTALL_ID },
            memory = memory,
            journal = journal,
            work = Dispatchers.Default,
        )
        lateinit var asked: Job
        Diag.sink = Diag.Sink { _, _, message, _ -> if ("state dump built in" in message) asked.cancel() }
        val begin = CompletableDeferred<Unit>()
        asked = launch(Dispatchers.Default) {
            begin.await()
            kept = source.gzipped()
        }
        begin.complete(Unit)
        asked.join()

        assertTrue(asked.isCancelled)
        assertNotNull(kept)
    }

    @Test
    fun `two who ask at once get two builds one after the other, never side by side`() = runBlocking {
        val now = AtomicInteger()
        val most = AtomicInteger()
        val source = source(
            preferences = {
                now.decrementAndGet()
                emptyMap()
            },
            given = {
                most.accumulateAndGet(now.incrementAndGet(), ::maxOf)
                inputs
            },
        )

        val asked = List(3) { async(Dispatchers.Default) { source.gzipped() } }
        asked.forEach { it.await() }

        assertEquals(1, most.get())
    }

    @Test
    fun `a stopped build leaves the way free for the next`() = runBlocking {
        val reading = CompletableDeferred<Unit>()
        var first = true
        val source = source(given = {
            if (first) {
                first = false
                reading.complete(Unit)
            }
            inputs
        })
        val asked = launch(Dispatchers.Default) { source.gzipped() }
        reading.await()
        asked.cancelAndJoin()

        assertTrue(source.gzipped().isNotEmpty())
    }

    private companion object {
        const val MB = 1024L * 1024L
    }
}
