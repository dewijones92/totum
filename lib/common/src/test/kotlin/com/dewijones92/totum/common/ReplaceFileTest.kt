package com.dewijones92.totum.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions

class ReplaceFileTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun names(): List<String> = tmp.root.list().orEmpty().sorted()

    private fun keptAside(name: String): List<File> =
        tmp.root.listFiles { f -> f.name.startsWith("$name.unreadable-") }.orEmpty().sortedBy { it.name }

    private fun modeOf(file: File) = PosixFilePermissions.toString(Files.getPosixFilePermissions(file.toPath()))

    @Test
    fun `replacing a file leaves the new text and no temp file`() {
        val file = File(tmp.root, "list.json").apply { writeText("a much longer earlier text than the new one") }

        file.writeTextReplacing("new")

        assertEquals("new", file.readText())
        assertEquals(listOf("list.json"), names())
    }

    @Test
    fun `a durable replace writes the same text`() {
        val file = File(tmp.root, "list.json").apply { writeText("old") }

        file.writeTextReplacing("new", durable = true)

        assertEquals("new", file.readText())
        assertEquals(listOf("list.json"), names())
    }

    @Test
    fun `a file is made where none was, with its folder`() {
        val file = File(tmp.root, "deep/er/list.json")

        file.writeTextReplacing("x")

        assertEquals("x", file.readText())
    }

    @Test
    fun `text that is not ASCII survives`() {
        val file = File(tmp.root, "list.json")

        file.writeTextReplacing("📭 ❌ café")

        assertEquals("📭 ❌ café", file.readText())
    }

    @Test
    fun `an owner-only file is made rw-------, and stays so when it is replaced`() {
        val file = File(tmp.root, "token.json")

        file.writeTextReplacing("one", ownerOnly = true)
        file.writeTextReplacing("two", ownerOnly = true)

        assertEquals("two", file.readText())
        assertEquals("rw-------", modeOf(file))
    }

    @Test
    fun `a replace that fails leaves the earlier file whole and no temp file, and tells the caller`() {
        val file = File(tmp.root, "list.json").apply { mkdirs() }
        File(file, "in-the-way").writeText("a folder with something in it cannot be replaced by a file")

        val failure = runCatching { file.writeTextReplacing("new") }.exceptionOrNull()

        assertTrue("an IOException, not $failure", failure is IOException)
        assertEquals(listOf("list.json"), names())
        assertEquals("a folder with something in it cannot be replaced by a file", File(file, "in-the-way").readText())
    }

    @Test
    fun `a file that cannot be read is copied aside under a dated name, and the original is left alone`() {
        val file = File(tmp.root, "downloads.json").apply { writeText("not json") }

        val kept = file.keepAsideUnreadable("test", "unreadable")

        val keptName = kept?.name.orEmpty()
        assertEquals("not json", kept?.readText())
        assertTrue(keptName, Regex("downloads\\.json\\.unreadable-\\d{8}T\\d{6}Z").matches(keptName))
        assertEquals("not json", file.readText())
    }

    @Test
    fun `a copy kept aside keeps the owner-only mode of a secret`() {
        val file = File(tmp.root, "token.json")
        file.writeTextReplacing("secret", ownerOnly = true)

        val kept = file.keepAsideUnreadable("test", "unreadable")

        assertEquals("rw-------", modeOf(kept ?: error("nothing kept")))
    }

    @Test
    fun `the same bytes are kept aside once, however often it is asked`() {
        val file = File(tmp.root, "downloads.json").apply { writeText("not json") }

        val first = file.keepAsideUnreadable("test", "unreadable")
        val second = file.keepAsideUnreadable("test", "unreadable")

        assertEquals(first, second)
        assertEquals(1, keptAside("downloads.json").size)
    }

    @Test
    fun `different bytes in the same second never overwrite an earlier copy`() {
        val file = File(tmp.root, "downloads.json").apply { writeText("first") }
        val one = file.keepAsideUnreadable("test", "unreadable")
        file.writeText("second")

        val two = file.keepAsideUnreadable("test", "unreadable")

        assertNotEquals(one, two)
        assertEquals("first", one?.readText())
        assertEquals("second", two?.readText())
    }

    @Test
    fun `nothing is kept for a file that is not there`() {
        assertNull(File(tmp.root, "missing.json").keepAsideUnreadable("test", "unreadable"))
        assertEquals(emptyList<String>(), names())
    }
}
