package com.dewijones92.totum.ytdlp.chaquopy

import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import com.dewijones92.totum.ytdlp.rescue.SelfCheckVerdict
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RescueProofTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val cache by lazy { YtDlpUpdateCache(temp.root) }

    private fun cachedRescue(): CachedUpdate {
        cache.install("2026.12.20", byteArrayOf(1))
        cache.wantRescue("test")
        return cache.activeUpdate()!!
    }

    private fun metadata(url: String?) = ExtractionResult.Success(
        MediaMetadata(
            "jNQXAC9IVRw",
            "t",
            null,
            null,
            null,
            listOf(MediaFormat("18", "mp4", 640, 360, true, true, null, url))
        ),
    )

    private fun run(update: CachedUpdate, active: String?, result: ExtractionResult): SelfCheckVerdict? =
        runBlocking { RescueProof.run(cache, update, { active }, { result }) }

    @Test
    fun `streams that carry a URL prove the rescue and it is kept`() {
        val update = cachedRescue()

        val verdict = run(update, active = "2026.12.20", result = metadata("https://v/18"))

        assertEquals(SelfCheckVerdict.Proven(1), verdict)
        assertTrue(cache.isProven("2026.12.20"))
        assertNull("a proven rescue withdraws the request", cache.rescueWanted())
        assertEquals("2026.12.20", cache.cachedVersion())
    }

    @Test
    fun `the known video failing like a broken yt-dlp rejects the rescue for good`() {
        val update = cachedRescue()

        val verdict = run(update, "2026.12.20", ExtractionResult.Failure.Extractor("Requested format is not available"))

        assertTrue(verdict is SelfCheckVerdict.Failed)
        assertNull(cache.activeUpdate())
        assertTrue(cache.isRejected("2026.12.20"))
    }

    @Test
    fun `an extraction with no usable stream URL is a failure, not a pass`() {
        val update = cachedRescue()

        val verdict = run(update, "2026.12.20", metadata(url = null))

        assertTrue(verdict is SelfCheckVerdict.Failed)
        assertTrue(cache.isRejected("2026.12.20"))
    }

    @Test
    fun `a network error, a bot check or a rate limit proves nothing either way`() {
        listOf(
            ExtractionResult.Failure.Network("offline"),
            ExtractionResult.Failure.Extractor("Sign in to confirm you're not a bot"),
            ExtractionResult.Failure.Extractor("The current session has been rate-limited by YouTube"),
        ).forEach { result ->
            val update = cachedRescue()

            val verdict = run(update, "2026.12.20", result)

            assertTrue(verdict is SelfCheckVerdict.Inconclusive)
            assertFalse(cache.isProven("2026.12.20"))
            assertFalse(cache.isRejected("2026.12.20"))
            assertEquals("2026.12.20", cache.cachedVersion())
        }
    }

    @Test
    fun `nothing is judged when this process is not running the cached rescue`() {
        val update = cachedRescue()

        val verdict =
            run(update, active = null, result = ExtractionResult.Failure.Extractor("Requested format is not available"))

        assertNull(verdict)
        assertEquals("the cached rescue is untouched", "2026.12.20", cache.cachedVersion())
        assertFalse(cache.isRejected("2026.12.20"))
    }

    @Test
    fun `no YouTube call is made when this process is not running the cached rescue`() {
        val update = cachedRescue()
        var asked = 0

        val verdict = runBlocking {
            RescueProof.run(cache, update, { null }, {
                asked++
                ExtractionResult.Failure.Network("never read")
            })
        }

        assertNull(verdict)
        assertEquals("extractions made for a self-check that was never going to count", 0, asked)
    }

    @Test
    fun `exactly one YouTube call is made when it is running the cached rescue`() {
        val update = cachedRescue()
        var asked = 0

        runBlocking {
            RescueProof.run(cache, update, { "2026.12.20" }, {
                asked++
                metadata("https://v/18")
            })
        }

        assertEquals(1, asked)
    }
}
