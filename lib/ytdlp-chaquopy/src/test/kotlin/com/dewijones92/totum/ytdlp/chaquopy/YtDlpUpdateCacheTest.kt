package com.dewijones92.totum.ytdlp.chaquopy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class YtDlpUpdateCacheTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun cache() = YtDlpUpdateCache(temp.root)

    @Test
    fun `empty cache reports nothing`() {
        assertNull(cache().activeWheelPath())
        assertNull(cache().cachedVersion())
    }

    @Test
    fun `install stores the wheel and replaces older ones`() {
        val cache = cache()
        cache.install("2025.07.10", byteArrayOf(1, 2, 3))
        cache.install("2025.07.13", byteArrayOf(4, 5, 6))

        assertEquals("2025.07.13", cache.cachedVersion())
        assertTrue(cache.activeWheelPath()!!.endsWith("yt_dlp-2025.07.13.whl"))
        // Only the newest wheel remains.
        assertEquals(1, temp.root.listFiles { f -> f.name.endsWith(".whl") }!!.size)
    }

    @Test
    fun `newest version wins when several wheels are present`() {
        File(temp.root, "yt_dlp-2025.01.05.whl").writeBytes(byteArrayOf(0))
        File(temp.root, "yt_dlp-2025.12.31.whl").writeBytes(byteArrayOf(0))
        assertEquals("2025.12.31", cache().cachedVersion())
    }

    @Test
    fun `the solver wheel and the yt-dlp wheel are kept side by side`() {
        val cache = cache()
        cache.install("2026.12.6", byteArrayOf(1))
        cache.installSolver("0.9.0", byteArrayOf(2))
        cache.installSolver("0.9.1", byteArrayOf(3))

        assertEquals("2026.12.6", cache.cachedVersion())
        assertEquals("0.9.1", cache.cachedSolverVersion())
        assertEquals(1, temp.root.listFiles { f -> f.name.startsWith("yt_dlp_ejs-") }!!.size)
        assertEquals("2026.12.6", cache.activeUpdate()!!.version)
        assertEquals("yt_dlp_ejs-0.9.1.whl", cache.activeUpdate()!!.solver!!.name)
    }

    @Test
    fun `a solver wheel alone is not an update`() {
        val cache = cache()
        cache.installSolver("0.9.0", byteArrayOf(2))

        assertNull(cache.activeUpdate())
        assertNull(cache.cachedVersion())
    }

    @Test
    fun `rejecting a pair drops both wheels and remembers the release`() {
        val cache = cache()
        cache.install("2026.12.6", byteArrayOf(1))
        cache.installSolver("0.9.0", byteArrayOf(2))

        cache.reject(cache.activeUpdate()!!)

        assertNull(cache.activeUpdate())
        assertNull(cache.cachedSolverVersion())
        assertTrue(cache.isRejected("2026.12.6"))
        assertFalse(cache.isRejected("2026.12.7"))
    }

    @Test
    fun `retiring the rescue in use drops its proven mark and wheels and remembers the release`() {
        val cache = cache()
        cache.install("2026.12.20", byteArrayOf(1))
        cache.markProven("2026.12.20")

        assertTrue(cache.retireRescue("2026.12.20", "failed on three videos"))

        assertNull(cache.activeUpdate())
        assertFalse(cache.isProven("2026.12.20"))
        assertTrue(cache.isRejected("2026.12.20"))
    }

    @Test
    fun `retiring a version that is not the cached one touches nothing`() {
        val cache = cache()
        cache.install("2026.12.20", byteArrayOf(1))
        cache.markProven("2026.12.20")

        assertFalse(cache.retireRescue("2026.12.19", "not the one cached"))

        assertEquals("2026.12.20", cache.cachedVersion())
        assertTrue(cache.isProven("2026.12.20"))
    }

    @Test
    fun `discarding an update drops it and its proof but does not condemn the release`() {
        val cache = cache()
        cache.install("2026.12.6", byteArrayOf(1))
        cache.markProven("2026.12.6")

        cache.discard(cache.activeUpdate()!!)

        assertNull(cache.activeUpdate())
        assertFalse(cache.isRejected("2026.12.6"))
        assertFalse(cache.isProven("2026.12.6"))
    }

    @Test
    fun `dropping the solver leaves the yt-dlp wheel`() {
        val cache = cache()
        cache.install("2026.12.6", byteArrayOf(1))
        cache.installSolver("0.9.0", byteArrayOf(2))

        cache.dropSolver()

        assertNull(cache.cachedSolverVersion())
        assertEquals("2026.12.6", cache.cachedVersion())
    }

    @Test
    fun `a rescue is wanted once and stays wanted until withdrawn`() {
        val cache = cache()
        assertNull(cache.rescueWanted())

        assertTrue(cache.wantRescue("three videos failed"))
        assertFalse("a second request is not new", cache.wantRescue("again"))
        assertEquals("three videos failed", cache.rescueWanted())

        cache.clearRescueWanted()
        assertNull(cache.rescueWanted())
    }

    @Test
    fun `a proven version is remembered for that version only`() {
        val cache = cache()
        cache.markProven("2026.12.20")

        assertTrue(cache.isProven("2026.12.20"))
        assertFalse(cache.isProven("2026.12.21"))
    }

    @Test
    fun `delete removes the wheel`() {
        val cache = cache()
        val path = cache.install("2025.07.13", byteArrayOf(1)).absolutePath
        cache.delete(path)
        assertNull(cache.cachedVersion())
    }
}
