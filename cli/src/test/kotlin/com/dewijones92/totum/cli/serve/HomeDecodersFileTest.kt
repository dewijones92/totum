package com.dewijones92.totum.cli.serve

import com.dewijones92.totum.data.home.PhoneDecoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.BasicFileAttributes

class HomeDecodersFileTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private val h264 = PhoneDecoder("video/avc", 1080, hardware = true)
    private val hevc = PhoneDecoder("video/hevc", 2160)

    private fun fileKey(file: File): Any? =
        Files.readAttributes(file.toPath(), BasicFileAttributes::class.java).fileKey()

    @Test
    fun `what was saved is what comes back`() {
        val file = File(tmp.root, "decoders.json")

        saveDecoders(file, mapOf("a" to listOf(h264), "b" to listOf(hevc)))

        assertEquals(mapOf("a" to listOf(h264), "b" to listOf(hevc)), loadDecoders(file))
    }

    @Test
    fun `saving again replaces the file rather than rewriting it in place, so a crash cannot leave half a list`() {
        val file = File(tmp.root, "decoders.json")
        saveDecoders(file, mapOf("a" to listOf(h264)))
        val before = fileKey(file)

        saveDecoders(file, mapOf("a" to listOf(h264), "b" to listOf(hevc)))

        assertNotEquals("the same file was rewritten in place", before, fileKey(file))
        assertEquals(mapOf("a" to listOf(h264), "b" to listOf(hevc)), loadDecoders(file))
        assertEquals("no temp file left behind", listOf("decoders.json"), tmp.root.list().orEmpty().toList())
    }

    @Test
    fun `a save that cannot finish leaves the previous list intact`() {
        val file = File(tmp.root, "decoders.json")
        saveDecoders(file, mapOf("a" to listOf(h264)))
        File(tmp.root, "decoders.json.next").mkdir()

        saveDecoders(file, mapOf("a" to listOf(h264), "b" to listOf(hevc)))

        assertEquals(mapOf("a" to listOf(h264)), loadDecoders(file))
    }
}
