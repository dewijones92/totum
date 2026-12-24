package com.dewijones92.totum.data.diagnostics

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class ExitTracesTest {

    @Test
    fun `an ANR trace is text and is kept as it is`() {
        val anr = "----- pid 16356 at 2026-12-22 06:11:40 -----\nCmd line: com.dewijones92.totum\n" +
            "\"main\" prio=5 tid=1 Blocked\n"

        assertEquals(anr, ExitTraces.excerpt(anr.toByteArray()))
    }

    @Test
    fun `nothing from a native tombstone's memory leaves the phone, so a token in it cannot`() {
        val memoryDump = "X-Totum-Token: abcdef123456"
        val tombstone = byteArrayOf(0x0a, 0x12) + "Abort message: 'scudo: out of memory'".toByteArray() +
            byteArrayOf(0x00, 0x01, 0x7f, 0x22, 0x05) + memoryDump.toByteArray() + byteArrayOf(0x10, 0x00, 0x02) +
            ByteArray(200) { (it % 7).toByte() }

        val excerpt = ExitTraces.excerpt(tombstone)

        assertFalse("the token from the memory dump is in the report: $excerpt", "abcdef123456" in excerpt)
        assertTrue(excerpt, excerpt.startsWith("a binary trace of ${tombstone.size} bytes"))
        assertTrue(excerpt, "not included" in excerpt)
    }

    @Test
    fun `a text trace goes through the report redactor before it is kept`() {
        val anr = "\"main\" prio=5 tid=1 Blocked\n  header X-Totum-Token: abcdef123456\n  at com.example.Foo.bar\n"

        val excerpt = ExitTraces.excerpt(anr.toByteArray())

        assertFalse("the token in the ANR text is in the report: $excerpt", "abcdef123456" in excerpt)
        assertTrue(excerpt, "at com.example.Foo.bar" in excerpt)
    }

    @Test
    fun `a long trace is cut and says by how much`() {
        val excerpt = ExitTraces.excerpt("x ".repeat(25).toByteArray(), maxChars = 20)

        assertEquals("x ".repeat(10) + "\n… cut at 20 of 50 characters", excerpt)
    }

    @Test
    fun `a trace longer than the read limit says only its start was read`() {
        val read = ExitTraces.readBounded(ByteArrayInputStream("y".repeat(40).toByteArray()), limit = 10)

        assertEquals(11, read.size)
        assertEquals(
            "y".repeat(10) + " (the trace was longer; only its first 10 bytes were read)",
            ExitTraces.excerpt(read, limit = 10)
        )
    }

    @Test
    fun `no trace says so`() {
        assertEquals("Android kept no trace for this end", ExitTraces.excerpt(null))
        assertEquals("Android kept no trace for this end", ExitTraces.excerpt(ByteArray(0)))
    }
}
