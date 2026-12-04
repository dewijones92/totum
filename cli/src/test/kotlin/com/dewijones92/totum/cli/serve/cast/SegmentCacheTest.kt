package com.dewijones92.totum.cli.serve.cast

import com.dewijones92.totum.cli.serve.sound.ProcessedSound
import com.dewijones92.totum.cli.serve.sound.nicenessFromEnv
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class SegmentCacheTest {

    private val root: File = Files.createTempDirectory("segment-cache").toFile()
    private var free = Long.MAX_VALUE

    private fun cache(cap: Long = 1_000, keepFree: Long = 0) =
        SegmentCache(root, cap, keepFree, freeBytes = { free })

    private fun bytes(size: Int, fill: Byte = 7) = ByteArray(size) { fill }

    @Test
    fun `a written segment reads back whole, and an unwritten one reads as missing`() {
        val keep = cache().open("film/abc")

        assertTrue(keep.write(3, bytes(100, 9)))

        assertArrayEquals(bytes(100, 9), keep.read(3))
        assertNull(keep.read(4))
    }

    @Test
    fun `the cache refuses a segment that would take it past its cap, across every open keep`() {
        val cache = cache(cap = 250)
        val first = cache.open("a")
        val second = cache.open("b")

        assertTrue(first.write(0, bytes(100)))
        assertTrue(second.write(0, bytes(100)))
        assertFalse("a third 100 bytes is over 250", first.write(1, bytes(100)))

        assertEquals(200L, cache.usedBytes)
    }

    @Test
    fun `the cache refuses a segment when the disk would be left with less than it must keep free`() {
        val cache = cache(keepFree = 500)
        val keep = cache.open("a")
        free = 550

        assertTrue(keep.write(0, bytes(40)))
        assertFalse(keep.write(1, bytes(100)))

        assertEquals(40L, cache.usedBytes)
    }

    @Test
    fun `releasing a keep removes its folder and gives its bytes back to the cap`() {
        val cache = cache(cap = 250)
        val gone = cache.open("gone")
        val stays = cache.open("stays")
        gone.write(0, bytes(100))
        gone.write(1, bytes(100))
        stays.write(0, bytes(40))

        gone.release()

        assertEquals(40L, cache.usedBytes)
        assertEquals(1, root.listFiles().orEmpty().size)
        assertTrue(stays.write(1, bytes(200)))
    }

    @Test
    fun `a new cache clears the folders an earlier run left behind and touches nothing else`() {
        File(root, "3-old-film").apply { mkdirs() }.resolve("0.m4s").writeBytes(bytes(10))
        File(root, "keep-me").mkdirs()
        File(root, "notes.txt").writeText("not a keep")

        cache()

        assertEquals(listOf("keep-me", "notes.txt"), root.listFiles().orEmpty().map { it.name }.sorted())
    }

    @Test
    fun `a label with slashes and spaces still makes one plain folder`() {
        val keep = cache().open("film one/0123 abc")

        keep.write(0, bytes(10))

        val folders = root.listFiles().orEmpty()
        assertEquals(1, folders.size)
        assertTrue(folders.single().name, folders.single().name.matches(Regex("""\d+-[A-Za-z0-9._-]+""")))
    }

    @Test
    fun `ffmpeg is run at a low priority when nice is there, and left alone when it is not or the setting is off`() {
        assertEquals(5, nicenessFromEnv(env = null, hasNice = true))
        assertEquals(10, nicenessFromEnv(env = "10", hasNice = true))
        assertNull(nicenessFromEnv(env = "off", hasNice = true))
        assertNull(nicenessFromEnv(env = null, hasNice = false))
        assertEquals(
            listOf("nice", "-n", "5", "ffmpeg", "-i", "x"),
            ProcessedSound(niceness = 5).niced(listOf("ffmpeg", "-i", "x")),
        )
        assertEquals(listOf("ffmpeg"), ProcessedSound(niceness = null).niced(listOf("ffmpeg")))
    }
}
