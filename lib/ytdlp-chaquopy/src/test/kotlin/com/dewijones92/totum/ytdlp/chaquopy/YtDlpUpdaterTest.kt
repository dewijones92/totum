package com.dewijones92.totum.ytdlp.chaquopy

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.YtDlpEngine
import com.dewijones92.totum.ytdlp.fake.FakeYtDlpEngine
import com.dewijones92.totum.ytdlp.rescue.BundledPair
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class YtDlpUpdaterTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val bundled = BundledPair(ytDlp = "2026.12.6", solver = "0.9.0")

    private fun cache() = YtDlpUpdateCache(temp.root)

    private fun fetch(pypi: FakePyPi, pair: BundledPair = bundled): Boolean =
        runBlocking { YtDlpUpdater(pypi.client(), cache(), pair).fetchRescueIfWanted() }

    private fun wanted() = cache().wantRescue("test: three distinct videos failed")

    @Test
    fun `a working bundled yt-dlp is never replaced by a newer one from PyPI`() {
        val pypi = FakePyPi(ytDlpVersion = "2099.01.01")

        assertFalse("nothing is wrong with the bundled yt-dlp, so nothing is installed", fetch(pypi))

        assertNull(cache().activeWheelPath())
        assertEquals("PyPI must not even be asked: ${pypi.requested}", emptyList<String>(), pypi.requested)
    }

    @Test
    fun `a rescue is fetched when the bundled yt-dlp was seen failing and PyPI has a newer one`() {
        wanted()
        val pypi = FakePyPi(ytDlpVersion = "2026.12.20", ytDlpRequiresSolver = "0.9.0")

        assertTrue(fetch(pypi))

        assertEquals("2026.12.20", cache().cachedVersion())
        assertNull("the bundled solver already serves it, so no solver is downloaded", cache().cachedSolverVersion())
        assertEquals(1, pypi.downloads().size)
        assertFalse("a fetched rescue is not trusted until its self-check passes", cache().isProven("2026.12.20"))
    }

    @Test
    fun `a rescue that needs a newer solver than the bundled one fetches that exact solver`() {
        wanted()
        val pypi = FakePyPi(
            ytDlpVersion = "2027.01.05",
            ytDlpRequiresSolver = "0.10.0",
            solvers = mapOf("0.10.0" to "0.10.2"),
        )

        assertTrue(fetch(pypi))

        assertEquals("2027.01.05", cache().cachedVersion())
        assertEquals("0.10.2", cache().cachedSolverVersion())
    }

    @Test
    fun `a rescue whose solver cannot be had is not installed`() {
        wanted()
        val pypi = FakePyPi(ytDlpVersion = "2027.01.05", ytDlpRequiresSolver = "0.10.0", solvers = emptyMap())

        assertFalse(fetch(pypi))

        assertNull(cache().activeUpdate())
    }

    @Test
    fun `a rescue whose solver is the wrong minor is not installed`() {
        wanted()
        val pypi = FakePyPi(
            ytDlpVersion = "2027.01.05",
            ytDlpRequiresSolver = "0.10.0",
            solvers = mapOf("0.10.0" to "0.9.0"),
        )

        assertFalse(fetch(pypi))

        assertNull(cache().activeUpdate())
        assertNull(cache().cachedSolverVersion())
    }

    @Test
    fun `a rescue that does not say which solver it needs is not installed`() {
        wanted()
        val pypi = FakePyPi(ytDlpVersion = "2027.01.05", ytDlpRequiresSolver = null)

        assertFalse(fetch(pypi))

        assertNull(cache().activeUpdate())
    }

    @Test
    fun `a PyPI release that is not newer than the bundled one is no rescue`() {
        wanted()
        val pypi = FakePyPi(ytDlpVersion = "2026.12.6")

        assertFalse(fetch(pypi))

        assertEquals("only the version question was asked: ${pypi.requested}", 1, pypi.requested.size)
        assertNull(cache().activeUpdate())
    }

    @Test
    fun `a release rejected earlier is not fetched again`() {
        wanted()
        cache().install("2026.12.20", byteArrayOf(1))
        cache().reject(cache().activeUpdate()!!)
        val pypi = FakePyPi(ytDlpVersion = "2026.12.20")

        assertFalse(fetch(pypi))

        assertTrue(pypi.downloads().isEmpty())
        assertNull(cache().activeUpdate())
    }

    @Test
    fun `a release that is already cached is not downloaded again`() {
        wanted()
        cache().install("2026.12.20", byteArrayOf(1))
        val pypi = FakePyPi(ytDlpVersion = "2026.12.20")

        assertFalse(fetch(pypi))

        assertTrue(pypi.downloads().isEmpty())
    }

    private class Broken : YtDlpEngine by FakeYtDlpEngine() {
        override suspend fun extract(url: HttpUrl): ExtractionResult =
            ExtractionResult.Failure.Extractor("ERROR: [youtube] x: Requested format is not available")
    }

    private fun fail(engine: YtDlpEngine, vararg ids: String) = runBlocking {
        ids.forEach { engine.extract(HttpUrl.parse("https://www.youtube.com/watch?v=$it")!!) }
    }

    @Test
    fun `a proven rescue that then keeps failing is withdrawn so the next start runs the bundled pair`() {
        val cache = cache().also {
            it.install("2026.12.20", byteArrayOf(1))
            it.markProven("2026.12.20")
        }
        var asked = 0
        val engine = YtDlpUpdater(FakePyPi().client(), cache, bundled)
            .watching(Broken(), rescueInUse = { "2026.12.20" }, onWanted = { asked++ })

        fail(engine, "aaaaaaaaaaa", "bbbbbbbbbbb")
        assertEquals("two failures are not yet a broken yt-dlp", "2026.12.20", cache.cachedVersion())
        fail(engine, "ccccccccccc")

        assertNull("the failing rescue is no longer an update to activate", cache.activeUpdate())
        assertFalse(cache.isProven("2026.12.20"))
        assertTrue(cache.isRejected("2026.12.20"))
        assertNotNull("a better rescue is wanted", cache.rescueWanted())
        assertEquals(1, asked)
    }

    @Test
    fun `after a failing rescue is withdrawn a newer one is fetched and the failed one never again`() {
        val cache = cache().also {
            it.install("2026.12.20", byteArrayOf(1))
            it.markProven("2026.12.20")
        }
        YtDlpUpdater(FakePyPi().client(), cache, bundled)
            .watching(Broken(), rescueInUse = { "2026.12.20" }, onWanted = {})
            .let { fail(it, "aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc") }

        assertFalse("the same release is not fetched again", fetch(FakePyPi(ytDlpVersion = "2026.12.20")))
        assertTrue("a newer release is", fetch(FakePyPi(ytDlpVersion = "2026.12.28")))

        assertEquals("2026.12.28", cache().cachedVersion())
        assertFalse(cache().isProven("2026.12.28"))
    }

    @Test
    fun `the bundled yt-dlp failing retires nothing`() {
        val cache = cache().also { it.install("2026.12.20", byteArrayOf(1)) }
        val engine = YtDlpUpdater(FakePyPi().client(), cache, bundled)
            .watching(Broken(), rescueInUse = { null }, onWanted = {})

        fail(engine, "aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc")

        assertEquals("2026.12.20", cache.cachedVersion())
        assertFalse(cache.isRejected("2026.12.20"))
    }

    @Test
    fun `an unreachable PyPI leaves the bundled yt-dlp in charge`() {
        wanted()
        val offline = FakePyPi(ytDlpVersion = "2026.12.20", reachable = false)

        assertFalse(fetch(offline))

        assertNull(cache().activeUpdate())
    }
}
