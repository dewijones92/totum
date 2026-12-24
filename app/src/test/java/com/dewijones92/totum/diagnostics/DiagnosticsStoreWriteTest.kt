package com.dewijones92.totum.diagnostics

import com.dewijones92.totum.common.Diag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.time.Duration

class DiagnosticsStoreWriteTest {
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

    @Test
    fun `a report still being written is not listed as pending, and is listed whole once written`() {
        val text = """{"note":"${"x".repeat(TEXT_CHARS)}"}"""
        var seenMidWrite: Map<String, String>? = null

        val written = DiagnosticsStore.writeIn(folder.root, NAME, text) { target, body ->
            target.writeText(body.take(body.length / 2))
            seenMidWrite = DiagnosticsStore.pendingIn(folder.root).associate { it.name to it.readText() }
            target.appendText(body.drop(body.length / 2))
        }

        assertEquals(
            "a reader listing the pending reports mid-write found a half-written one: $seenMidWrite",
            emptyMap<String, String>(),
            seenMidWrite,
        )
        assertEquals(listOf(NAME), DiagnosticsStore.pendingIn(folder.root).map { it.name })
        assertEquals(File(folder.root, NAME), written)
        assertEquals(text, written.readText())
        assertFalse(File(folder.root, NAME + DiagnosticsStore.WRITING_SUFFIX).exists())
    }

    @Test
    fun `a report that cannot be moved into place leaves nothing half-written behind and says why`() {
        File(folder.root, NAME).mkdirs()
        File(folder.root, "$NAME/occupied").writeText("in the way")

        val thrown = runCatching { DiagnosticsStore.writeIn(folder.root, NAME, "{}") }.exceptionOrNull()

        assertTrue("expected an IOException, got $thrown", thrown is IOException)
        assertFalse(File(folder.root, NAME + DiagnosticsStore.WRITING_SUFFIX).exists())
        assertTrue(logged.toString(), logged.any { NAME in it && "could not be moved into place" in it })
    }

    @Test
    fun `a half-written report left by a process that died is swept after an hour, one being written is not`() {
        val stale = partial("0001", ageMs = Duration.ofHours(2).toMillis())
        val fresh = partial("0002", ageMs = Duration.ofMinutes(5).toMillis())

        DiagnosticsStore.prune(folder.root, now)

        assertFalse(stale.exists())
        assertTrue(fresh.exists())
        assertTrue(logged.toString(), logged.any { stale.name in it && "half-written report" in it })
        assertFalse(logged.toString(), logged.any { fresh.name in it })
    }

    @Test
    fun `an exit report is not written when it would push out a report still waiting, and says why`() {
        val waiting = (1..DiagnosticsStore.MAX_PENDING).map { waitingReport(it, bytes = 10) }

        val written = DiagnosticsStore.writeWithoutDisplacing(folder.root, "{}", "the exit report", now, NAME)

        assertNull(written)
        assertEquals(waiting.map { it.name }, DiagnosticsStore.pendingIn(folder.root).map { it.name })
        assertTrue(waiting.all { File(folder.root, "${it.name}.receipt").exists() })
        assertTrue(logged.toString(), logged.any { "the exit report not written" in it && "50 report(s)" in it })
    }

    @Test
    fun `an exit report is not written when it would take the waiting reports past the size cap`() {
        val big = waitingReport(1, bytes = 0).also {
            RandomAccessFile(it, "rw").use { file -> file.setLength(DiagnosticsStore.MAX_TOTAL_BYTES - 10) }
            it.setLastModified(now)
        }

        val written = DiagnosticsStore.writeWithoutDisplacing(
            folder.root,
            "{\"note\":\"${"x".repeat(TEXT_CHARS)}\"}",
            "the exit report",
            now,
            NAME,
        )

        assertNull(written)
        assertEquals(listOf(big.name), DiagnosticsStore.pendingIn(folder.root).map { it.name })
        assertTrue(logged.toString(), logged.any { "the exit report not written" in it && "MB" in it })
    }

    @Test
    fun `with room an exit report is written and nothing waiting is dropped`() {
        val waiting = (1..3).map { waitingReport(it, bytes = 10) }

        val written = DiagnosticsStore.writeWithoutDisplacing(folder.root, "{}", "the exit report", now, NAME)

        assertEquals(File(folder.root, NAME), written)
        assertEquals(
            waiting.map { it.name } + NAME,
            DiagnosticsStore.pendingIn(folder.root).map { it.name },
        )
    }

    private fun waitingReport(n: Int, bytes: Int): File =
        File(folder.root, "%013d-waiting.json".format(n)).also {
            it.writeText("x".repeat(bytes))
            it.setLastModified(now)
            File(folder.root, "${it.name}.receipt").writeText("sent state")
        }

    private fun partial(name: String, ageMs: Long): File =
        File(folder.root, "$name.json${DiagnosticsStore.WRITING_SUFFIX}").also {
            it.writeText("{\"note\":")
            it.setLastModified(now - ageMs)
        }

    private companion object {
        const val NAME = "1765900000000-report.json"
        const val TEXT_CHARS = 4_096
    }
}
