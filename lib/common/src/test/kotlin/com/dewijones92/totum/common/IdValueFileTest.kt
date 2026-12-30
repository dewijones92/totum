package com.dewijones92.totum.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class IdValueFileTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val file get() = File(folder.root, "counts.txt")

    private fun counts(at: File? = file) = IdValueFile(at, "counts", "test", valueOf = String::toIntOrNull)

    private fun keptAside(): List<String> = folder.root.listFiles().orEmpty()
        .filter { it.name.startsWith("counts.txt.unreadable-") }.map { it.readText() }

    @Test
    fun `what is saved is read again, in lines of an id, a tab and a value`() {
        counts().save { mapOf("group:a" to 3, "with a\ttab" to 4) }

        assertEquals("group:a\t3\nwith a\ttab\t4\n", file.readText())
        assertEquals(mapOf("group:a" to 3, "with a\ttab" to 4), counts().load())
    }

    @Test
    fun `a line that cannot be read costs that line alone, and the file is kept aside before it is written again`() {
        val half = "a\t1\nb\tmany\nc"
        file.writeText(half)

        val read = counts().load()
        counts().save { read }

        assertEquals(mapOf("a" to 1), read)
        assertEquals(listOf(half), keptAside())
    }

    @Test
    fun `a file that is not there or empty is nothing, and nothing is kept aside`() {
        assertEquals(emptyMap<String, Int>(), counts().load())
        file.writeText("")
        assertEquals(emptyMap<String, Int>(), counts().load())
        assertEquals(emptyList<String>(), keptAside())
    }

    @Test
    fun `a file that cannot be opened is nothing, and does not throw`() {
        file.mkdirs()

        assertEquals(emptyMap<String, Int>(), counts().load())
        counts().save { mapOf("a" to 1) }
    }

    @Test
    fun `the old file is whole until the new one takes its place`() {
        file.writeText("a\t1\n")
        val old = file.inputStream()

        counts().save { mapOf("b" to 2) }

        assertEquals("a\t1\n", old.use { it.readBytes().toString(Charsets.UTF_8) })
        assertEquals(mapOf("b" to 2), counts().load())
    }

    @Test
    fun `without a file nothing is read or written`() {
        counts(at = null).save { error("not asked") }

        assertTrue(counts(at = null).load().isEmpty())
    }
}
