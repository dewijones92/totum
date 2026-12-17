package com.dewijones92.totum.backup

import com.dewijones92.totum.common.Diag
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupExtraTest {

    private val lines = mutableListOf<Pair<Diag.Level, String>>()

    @After
    fun silence() {
        Diag.sink = Diag.Sink { _, _, _, _ -> }
    }

    private fun capturing() {
        Diag.sink = Diag.Sink { level, tag, message, _ -> if (tag == "test") lines += level to message }
    }

    private val base = object : BackupService.BackupSettings {
        override fun export(): Map<String, String> = mapOf("base" to "1")
        override fun restore(values: Map<String, String>) = Unit
    }

    private fun extra(
        what: String,
        read: () -> String? = { null },
        apply: (String) -> Unit = {},
    ): BackupService.BackupSettings = base.withExtra("extra.v1", "test", what, read, apply)

    @Test
    fun `a backup without the extra says so in words that read whatever the extra is called`() {
        capturing()

        extra("the last Play on… device").restore(emptyMap())
        extra("the colours chosen for devices").restore(emptyMap())
        extra("bedtime settings").restore(emptyMap())

        assertEquals(
            listOf(
                "dewidebug backup restore: this backup does not carry the last Play on… device",
                "dewidebug backup restore: this backup does not carry the colours chosen for devices",
                "dewidebug backup restore: this backup does not carry bedtime settings",
            ),
            lines.map { it.second },
        )
    }

    @Test
    fun `an unreadable extra is logged as a warning in words that read, and never thrown`() {
        capturing()

        extra("the last Play on… device") { error("not json") }.restore(mapOf("extra.v1" to "{"))

        val (level, message) = lines.single()
        assertEquals(Diag.Level.WARN, level)
        val expected = "dewidebug backup restore: the last Play on… device in this backup could not be read"
        assertTrue(message, message.startsWith(expected))
    }

    @Test
    fun `an extra is exported when it has a value, and restored and logged from its key`() {
        capturing()
        var applied: String? = null

        val settings = extra("bedtime settings", read = { "saved" }) { applied = it }

        assertEquals(mapOf("base" to "1", "extra.v1" to "saved"), settings.export())
        assertEquals(mapOf("base" to "1"), extra("bedtime settings").export())
        settings.restore(mapOf("extra.v1" to "saved"))
        assertEquals("saved", applied)
        assertEquals(
            listOf("dewidebug backup restore: bedtime settings restored from key extra.v1"),
            lines.map { it.second },
        )
    }
}
