package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.Duration

class DiagnosticsStorePruneTest {
    @get:Rule val folder = TemporaryFolder()

    private val now = 2_000_000_000_000L
    private val logged = mutableListOf<String>()
    private var sinkBefore: Diag.Sink? = null

    @Before fun capture() {
        sinkBefore = Diag.sink
        Diag.sink = Diag.Sink { _, tag, message, _ -> if (tag == "diagnostics") logged += message }
    }

    @After fun restore() {
        sinkBefore?.let { Diag.sink = it }
    }

    private fun pending(name: String, bytes: Int = 10, ageMs: Long = 0): File =
        File(folder.root, "$name.json").also {
            it.writeBytes(ByteArray(bytes))
            it.setLastModified(now - ageMs)
        }

    private fun names(): List<String> = folder.root.listFiles { f -> f.extension == "json" }.orEmpty().map {
        it.name
    }.sorted()

    @Test
    fun `a report older than the age cap is dropped, with its receipt, and the log says why`() {
        val old = pending("0001", ageMs = Duration.ofDays(15).toMillis())
        ReportReceipt(old).write(Receipt("20261114T120000-abcd1234", 2))
        pending("0002", ageMs = Duration.ofDays(13).toMillis())

        val dropped = DiagnosticsStore.prune(folder.root, now)

        assertEquals(listOf("0002.json"), names())
        assertFalse(File(folder.root, "0001.json.receipt").exists())
        assertEquals(listOf("0001.json"), dropped.map { it.name })
        assertTrue(logged.any { "0001.json" in it && "older than 14 days" in it })
    }

    @Test
    fun `past fifty reports the oldest go first`() {
        repeat(53) { pending("%04d".format(it)) }

        val dropped = DiagnosticsStore.prune(folder.root, now)

        assertEquals(3, dropped.size)
        assertEquals(50, names().size)
        assertEquals("0003.json", names().first())
        assertTrue(logged.any { "more than 50 reports" in it })
    }

    @Test
    fun `past the size cap the oldest go first, but the newest is never dropped for size alone`() {
        val big = 10 * 1024 * 1024
        repeat(6) { pending("%04d".format(it), bytes = big) }

        val dropped = DiagnosticsStore.prune(folder.root, now)

        assertEquals(listOf("0002.json", "0003.json", "0004.json", "0005.json"), names())
        assertEquals(2, dropped.size)
        assertTrue(logged.any { "40 MB" in it })

        val alone = File(folder.newFolder(), "x")
        alone.mkdirs()
        File(alone, "0001.json").also {
            it.writeBytes(ByteArray(45 * 1024 * 1024))
            it.setLastModified(now)
        }
        assertEquals(emptyList<DroppedReport>(), DiagnosticsStore.prune(alone, now))
    }

    @Test
    fun `a receipt whose report has gone is swept, and a saved state older than a day is deleted`() {
        pending("0001")
        File(folder.root, "9999.json.receipt").writeText("x\n1\n")
        val stale = File(folder.root, "state-cache.gz").also {
            it.writeBytes(byteArrayOf(1))
            it.setLastModified(now - Duration.ofHours(25).toMillis())
        }

        DiagnosticsStore.prune(folder.root, now)

        assertFalse(File(folder.root, "9999.json.receipt").exists())
        assertFalse(stale.exists())
        assertEquals(listOf("0001.json"), names())
    }

    @Test
    fun `nothing is dropped, and nothing logged, when everything is within the caps`() {
        repeat(3) { pending("%04d".format(it)) }

        assertEquals(emptyList<DroppedReport>(), DiagnosticsStore.prune(folder.root, now))
        assertEquals(emptyList<String>(), logged)
    }
}
