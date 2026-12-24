package com.dewijones92.totum.diagnostics

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StateCacheTest {
    @get:Rule val folder = TemporaryFolder()

    private val dump = byteArrayOf(1, 2, 3, 4)
    private var built = 0
    private var clock = 10_000_000L

    private val build: suspend () -> ByteArray? = {
        built++
        dump
    }

    private fun cache(file: File?, maxSaveBytes: Long = 1_000_000) =
        StateCache(file, now = { clock }, maxAgeMs = 3_600_000, maxSaveBytes = maxSaveBytes)

    @Test
    fun `a dump is built once and kept on disk, so a second cache over the same file does not build it again`() =
        runBlocking {
            val saved = File(folder.root, "state-cache.gz")
            val first = requireNotNull(cache(saved).bytes(build))
            assertFalse(first.reused)
            assertEquals(1, built)
            assertEquals(dump.toList(), saved.readBytes().toList())
            assertFalse("no half-written file is left beside it", File(folder.root, "state-cache.gz.tmp").exists())

            val second = requireNotNull(cache(saved).bytes(build))

            assertTrue(second.reused)
            assertEquals(1, built)
            assertEquals(dump.toList(), second.bytes.toList())
        }

    @Test
    fun `a dump older than its age is built afresh and replaces the saved one`() = runBlocking {
        val saved = File(folder.root, "state-cache.gz")
        saved.writeBytes(byteArrayOf(9))
        saved.setLastModified(clock - 3_600_001)

        val held = requireNotNull(cache(saved).bytes(build))

        assertFalse(held.reused)
        assertEquals(1, built)
        assertEquals(dump.toList(), saved.readBytes().toList())
    }

    @Test
    fun `a dump that is part-sent is not rebuilt at that age, or the parts at the sink would be worth nothing`() =
        runBlocking {
            val saved = File(folder.root, "state-cache.gz")
            saved.writeBytes(byteArrayOf(9, 9, 9))
            saved.setLastModified(clock - 3_600_001)
            val asked = mutableListOf<Long>()
            val cache = StateCache(saved, now = { clock }, maxAgeMs = 3_600_000) { bytes ->
                asked += bytes
                true
            }

            val held = requireNotNull(cache.bytes(build))

            assertTrue(held.reused)
            assertEquals(0, built)
            assertEquals(listOf(3L), asked)
        }

    @Test
    fun `an empty saved file is not trusted`() = runBlocking {
        val saved = File(folder.root, "state-cache.gz")
        saved.writeBytes(ByteArray(0))
        saved.setLastModified(clock)

        cache(saved).bytes(build)

        assertEquals(1, built)
    }

    @Test
    fun `a dump that could not be built saves nothing and is built again next time`() = runBlocking {
        val saved = File(folder.root, "state-cache.gz")

        assertNull(cache(saved).bytes { null })
        assertFalse(saved.exists())
        cache(saved).bytes(build)

        assertEquals(1, built)
    }

    @Test
    fun `a dump bigger than the most worth keeping is handed back but not saved`() = runBlocking {
        val saved = File(folder.root, "state-cache.gz")

        val held = requireNotNull(cache(saved, maxSaveBytes = 2).bytes(build))

        assertEquals(dump.toList(), held.bytes.toList())
        assertFalse(saved.exists())
    }

    @Test
    fun `with no file the dump is held in memory for the life of the cache`() = runBlocking {
        val memory = cache(null)

        memory.bytes(build)
        val again = requireNotNull(memory.bytes(build))

        assertTrue(again.reused)
        assertEquals(1, built)
    }

    @Test
    fun `clearing deletes the saved file and the next call builds again`() = runBlocking {
        val saved = File(folder.root, "state-cache.gz")
        val c = cache(saved)
        c.bytes(build)

        c.clear()

        assertFalse(saved.exists())
        c.bytes(build)
        assertEquals(2, built)
    }
}
