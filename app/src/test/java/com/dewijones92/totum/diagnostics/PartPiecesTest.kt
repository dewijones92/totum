package com.dewijones92.totum.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PartPiecesTest {
    @get:Rule val folder = TemporaryFolder()

    private fun answer(code: Int?, part: String? = null, retryAfter: String? = null) =
        PartAnswer.of(SinkAnswer(SinkReply(code, null), part, retryAfter))

    @Test
    fun `only an answer with no word about parts says the sink does not take them`() {
        assertTrue(answer(400) is PartAnswer.NoParts)
        assertTrue(answer(404) is PartAnswer.NoParts)
        assertTrue("a proxy's page is no answer from the sink", answer(200) is PartAnswer.NoParts)

        assertTrue(answer(null) is PartAnswer.Trouble)
        assertTrue(answer(500) is PartAnswer.Trouble)
        assertTrue(answer(502) is PartAnswer.Trouble)
        assertTrue(answer(503) is PartAnswer.Wait)
        assertTrue(answer(429) is PartAnswer.Wait)
        assertTrue(answer(401) is PartAnswer.Over)
        assertTrue(answer(202, "final") is PartAnswer.Over)
        assertTrue("the sink's own refusal of the whole body", answer(400, "final") is PartAnswer.Over)
    }

    @Test
    fun `what the sink holds is read strictly`() {
        assertEquals(1_024L, (answer(200, "have=1024") as PartAnswer.Have).bytes)
        assertEquals(0L, (answer(409, "have=0") as PartAnswer.Have).bytes)
        assertTrue((answer(413, "have=5") as PartAnswer.Have).tooBig)
        listOf("have=", "have=-1", "have=99999999999", "have=1 ", "HAVE=1", "").forEach { said ->
            assertTrue("\"$said\"", answer(200, said) is PartAnswer.NoParts)
        }
    }

    @Test
    fun `Retry-After is honoured within reason, and a bare refusal waits twelve seconds`() {
        fun wait(retryAfter: String?) = (answer(503, retryAfter = retryAfter) as PartAnswer.Wait).ms

        assertEquals(12_000L, wait(null))
        assertEquals(5_000L, wait("5"))
        assertEquals(1_000L, wait("0"))
        assertEquals(60_000L, wait("86400"))
        assertEquals(12_000L, wait("Thu, 24 Dec 2026 12:00:00 GMT"))
    }

    @Test
    fun `parts grow quickly on a fast link and stay inside their limits`() {
        val sizer = PartSizer()
        assertEquals(256 * 1024, sizer.size)

        sizer.took(sizer.size, 200)
        assertEquals(1024 * 1024, sizer.size)
        repeat(5) { sizer.took(sizer.size, 200) }
        assertEquals(PartSizer.MAX, sizer.size)
        repeat(20) { sizer.failed(sizer.size) }
        assertEquals(PartSizer.MIN, sizer.size)
    }

    @Test
    fun `a slow part makes the next one fit about twelve seconds`() {
        val sizer = PartSizer()

        sizer.took(240_000, 24_000)

        assertEquals(120_000, sizer.size)
    }

    @Test
    fun `the short last part of an upload does not shrink the next upload`() {
        val sizer = PartSizer()

        sizer.took(20_000, 900)

        assertEquals(PartSizer.START, sizer.size)
    }

    @Test
    fun `a few requests go at once, then one every seven seconds`() {
        var clock = 0L
        val pacer = PartPacer(now = { clock })
        repeat(PartPacer.QUICK) {
            assertEquals(0L, pacer.waitMs())
            pacer.started()
        }

        assertEquals(PartPacer.EVERY_MS, pacer.waitMs())
        clock += PartPacer.EVERY_MS
        assertEquals(0L, pacer.waitMs())
        pacer.started()
        assertEquals(PartPacer.EVERY_MS, pacer.waitMs())

        clock += 10 * 60_000
        repeat(PartPacer.QUICK) {
            assertEquals(0L, pacer.waitMs())
            pacer.started()
        }
        assertEquals("a long rest saves up no more than the few", PartPacer.EVERY_MS, pacer.waitMs())
    }

    @Test
    fun `how far an upload got survives a restart and is forgotten when asked`() {
        val file = File(folder.root, "part-sent.tsv")
        PartSentLog(file) { 5L }.apply {
            note("a.json", 30, 100)
            note(PartSentLog.STATE, 100, 100)
        }

        val again = PartSentLog(file)
        assertEquals(PartSent("a.json", 30, 100, 5), again.of("a.json"))
        assertEquals(30, again.of("a.json")?.percent)
        assertEquals(listOf("a.json"), again.all().filter { it.unfinished }.map { it.name })

        again.keepOnly(setOf(PartSentLog.STATE))
        assertNull(PartSentLog(file).of("a.json"))
        again.forget(PartSentLog.STATE)
        assertEquals(emptyList<PartSent>(), PartSentLog(file).all())
    }

    @Test
    fun `a damaged record of how far uploads got is read for what it still says`() {
        val file = File(folder.root, "part-sent.tsv")
        file.writeText("nonsense\nb.json\tx\t1\t2\na.json\t30\t100\t5\n")

        assertEquals(listOf("a.json"), PartSentLog(file).all().map { it.name })
    }
}
