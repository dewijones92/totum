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
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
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
        @Volatile var available = 600L

        @Volatile var native = 64L

        @Volatile var heap = 62L

        @Volatile var onClear: () -> Unit = {}
        override fun heapBytes(): Long = heap * MB
        override fun nativeBytes(): Long = native * MB
        override fun allocatedBytes(): Long = 0
        override fun phone(): PhoneMemory = PhoneMemory(available * MB, LINE * MB)
        override fun clearRubbish() = onClear()
        override fun processorNanos(): Long = System.nanoTime()
    }

    private val memory = Memory()
    private val journal = StateBuildJournal(null)
    private val pauses = mutableListOf<Long>()
    private val holds = mutableListOf<Long>()
    private var clock = 1_000_000L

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
        onHold: () -> Unit = {},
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
        hold = {
            holds += it
            onHold()
        },
        now = { clock },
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
    fun `a build waits until the phone has room for a whole one, then goes ahead`() = runBlocking {
        memory.available = 100

        source(onPause = { if (pauses.size == 2) memory.available = 130 }).gzipped()

        assertEquals(listOf(5_000L, 5_000L), pauses)
        assertTrue(logged.toString(), logged.any { "100 MB available of the 118 MB it takes to begin" in it })
    }

    @Test
    fun `a phone that never has the room begins no build, reads nothing, and says so in the next report`() =
        runBlocking {
            memory.available = 100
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
            assertTrue("100 MB available" in journal.diagnostics().getValue("stateDump.notBegun"))
        }

    @Test
    fun `a person's own report goes ahead under Android's line, where a background one waits`() = runBlocking {
        memory.available = 132

        assertTrue(source().gzipped(BuildFor.A_TAP).isNotEmpty())
        assertTrue(source().gzipped(BuildFor.A_PERSONS_REPORT).isNotEmpty())
        val background = runCatching { source().gzipped(BuildFor.THE_BACKGROUND) }.exceptionOrNull()

        assertTrue(background.toString(), background is MemoryIsLow)
        memory.available = 176
        assertTrue(source().gzipped(BuildFor.THE_BACKGROUND).isNotEmpty())
    }

    @Test
    fun `memory that runs low for a moment holds the build still and does not read anything again`() = runBlocking {
        var reads = 0

        val dump = source(
            onHold = { if (holds.size == 3) memory.available = 60 },
            given = {
                reads++
                memory.available = 40
                inputs
            },
        ).gzipped()

        assertTrue(dump.isNotEmpty())
        assertEquals(1, reads)
        assertEquals(3, holds.size)
    }

    @Test
    fun `a dip that is the build's own rubbish is cleared, and the build goes on without standing still`() =
        runBlocking {
            var reads = 0
            memory.available = 132
            memory.onClear = {
                memory.heap = 90
                memory.available = 104
            }

            val dump = source(given = {
                reads++
                memory.heap = 167
                memory.available = 27
                inputs
            }).gzipped()

            assertTrue(dump.isNotEmpty())
            assertEquals(1, reads)
            assertEquals(emptyList<Long>(), holds)
            assertTrue(logged.toString(), logged.any { "cleared its rubbish" in it && "27 MB available" in it })
        }

    @Test
    fun `a build is not called too big for rubbish that can be cleared`() = runBlocking {
        memory.available = 4_000
        memory.onClear = { memory.heap = 90 }

        val dump = source(given = {
            memory.heap = 300
            inputs
        }).gzipped()

        assertTrue(dump.isNotEmpty())
    }

    @Test
    fun `memory that stays low stops the build part-way, and it is not called unfinished`() = runBlocking {
        val failure = runCatching {
            source(given = {
                memory.available = 40
                inputs
            }).gzipped()
        }.exceptionOrNull()

        assertTrue(failure.toString(), failure is MemoryIsLow)
        assertEquals(20_000L, holds.sum())
        assertTrue(
            logged.toString(),
            logged.any { "state dump not built: stopped at the stage \"reading preferences\"" in it },
        )
        val last = journal.diagnostics().getValue("stateDump.last")
        assertTrue(last, last.startsWith("⏹️"))
        assertTrue(last, "600 MB available at the start, 40 MB at least and 40 MB at the end" in last)
        assertTrue(last, "Android's line is 216 MB" in last)
    }

    @Test
    fun `after one that had to stop, a retry reads nothing until the phone is roomy, but a tap may try`() =
        runBlocking {
            var reads = 0
            var dips = true
            val source = source(given = {
                reads++
                if (dips) memory.available = 40
                inputs
            })
            runCatching { source.gzipped(BuildFor.A_PERSONS_REPORT) }
            dips = false
            memory.available = 200

            repeat(5) { runCatching { source.gzipped(BuildFor.A_PERSONS_REPORT) } }
            assertEquals("each retry would have read everything again", 1, reads)

            source.gzipped(BuildFor.A_TAP)
            assertEquals(2, reads)
        }

    @Test
    fun `a retry goes ahead at once when the phone is roomy, and after ten minutes when it is not`() = runBlocking {
        var dips = true
        val source = source(given = {
            if (dips) memory.available = 40
            inputs
        })
        runCatching { source.gzipped(BuildFor.A_PERSONS_REPORT) }

        memory.available = 200
        dips = false
        clock += 10 * 60_000L
        assertTrue(source.gzipped(BuildFor.A_PERSONS_REPORT).isNotEmpty())

        dips = true
        runCatching { source.gzipped(BuildFor.A_PERSONS_REPORT) }
        dips = false
        memory.available = 280
        assertTrue(source.gzipped(BuildFor.A_PERSONS_REPORT).isNotEmpty())
    }

    @Test
    fun `a build that takes 756 MB for itself is stopped as its own fault, however much the phone has`() =
        runBlocking {
            memory.available = 4_000

            val failure = runCatching {
                source(given = {
                    memory.native = 756
                    inputs
                }).gzipped()
            }.exceptionOrNull()

            assertTrue(failure.toString(), failure is BuildGrewTooBig)
        }

    @Test
    fun `a dump carries how it went itself and how the ones before it ended, also the failed ones`() = runBlocking {
        runCatching { source(given = { error("the database is closed") }).gzipped() }

        val said = StateDump.unpack(source().gzipped()).getValue("builds").jsonArray.map { it.jsonPrimitive.content }

        assertEquals(said.toString(), 2, said.size)
        assertTrue(said[0], said[0].startsWith("⏹️"))
        assertTrue(said[1], said[1].startsWith("🔨 this one") && "backup" in said[1])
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
        const val LINE = 216L
    }
}
