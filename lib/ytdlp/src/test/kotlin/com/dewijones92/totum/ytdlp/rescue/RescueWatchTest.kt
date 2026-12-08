package com.dewijones92.totum.ytdlp.rescue

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.MediaFormat
import com.dewijones92.totum.ytdlp.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RescueWatchTest {

    private val cache = InMemoryRescueLedger()
    private var asked = 0
    private val watch = RescueWatch(cache, "the bundled yt-dlp 2026.12.6", onWanted = { asked++ })

    private fun video(id: String) = HttpUrl.parse("https://www.youtube.com/watch?v=$id")!!

    private val brokenYtDlp = ExtractionResult.Failure.Extractor(
        "ERROR: [youtube] x: Requested format is not available"
    )

    private fun playable() = ExtractionResult.Success(
        MediaMetadata(
            id = "x",
            title = "t",
            uploader = null,
            durationSeconds = null,
            thumbnailUrl = null,
            formats = listOf(MediaFormat("18", "mp4", 640, 360, true, true, null, "https://v/18")),
        ),
    )

    @Test
    fun `engine-fault signals are told apart from an unavailable video`() {
        assertTrue(RescueSignals.isEngineFault("Requested format is not available. Use --list-formats"))
        assertTrue(RescueSignals.isEngineFault("Challenge solver lib script version 0.8.0 is not supported"))
        assertFalse(RescueSignals.isEngineFault("Video unavailable. This video has been removed"))
        assertFalse(RescueSignals.isEngineFault("Private video. Sign in if you have been granted access"))
    }

    @Test
    fun `one failing video is not a broken yt-dlp`() {
        watch.observe(video("aaaaaaaaaaa"), brokenYtDlp, rescueInUse = null)
        watch.observe(video("aaaaaaaaaaa"), brokenYtDlp, rescueInUse = null)

        assertNull(cache.rescueWanted())
        assertEquals(0, asked)
    }

    @Test
    fun `three distinct videos failing in a row want a rescue, once`() {
        listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc", "ddddddddddd").forEach {
            watch.observe(video(it), brokenYtDlp, rescueInUse = null)
        }

        assertNotNull(cache.rescueWanted())
        assertTrue(cache.rescueWanted()!!.contains("2026.12.6"))
        assertEquals("asked exactly when the threshold was reached", 1, asked)
    }

    @Test
    fun `a success between failures starts the count again`() {
        watch.observe(video("aaaaaaaaaaa"), brokenYtDlp, null)
        watch.observe(video("bbbbbbbbbbb"), brokenYtDlp, null)
        watch.observe(video("zzzzzzzzzzz"), playable(), null)
        watch.observe(video("ccccccccccc"), brokenYtDlp, null)
        watch.observe(video("ddddddddddd"), brokenYtDlp, null)

        assertNull(cache.rescueWanted())
        assertEquals(0, asked)
    }

    @Test
    fun `network errors and ordinary extractor errors never count`() {
        listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc").forEach {
            watch.observe(video(it), ExtractionResult.Failure.Network("timeout"), null)
            watch.observe(video(it), ExtractionResult.Failure.Extractor("Video unavailable"), null)
        }

        assertNull(cache.rescueWanted())
    }

    @Test
    fun `the bundled yt-dlp working again withdraws the request`() {
        cache.wantRescue("earlier")

        watch.observe(video("aaaaaaaaaaa"), playable(), rescueInUse = null)

        assertNull(cache.rescueWanted())
    }

    private class Retiring : RescueLedger by InMemoryRescueLedger() {
        val retired = mutableListOf<String>()

        override fun retireRescue(version: String, reason: String): Boolean = retired.add(version)
    }

    @Test
    fun `a rescue in use that keeps failing on distinct videos is retired, once, at the same threshold`() {
        val ledger = Retiring()
        val watch = RescueWatch(ledger, "the bundled yt-dlp 2026.12.6", onWanted = { asked++ })

        listOf("aaaaaaaaaaa", "bbbbbbbbbbb").forEach { watch.observe(video(it), brokenYtDlp, "2026.12.20") }
        assertEquals("not yet", emptyList<String>(), ledger.retired)

        listOf("ccccccccccc", "ddddddddddd").forEach { watch.observe(video(it), brokenYtDlp, "2026.12.20") }

        assertEquals(listOf("2026.12.20"), ledger.retired)
        assertNotNull(ledger.rescueWanted())
        assertEquals(1, asked)
    }

    @Test
    fun `the bundled yt-dlp failing retires no rescue`() {
        val ledger = Retiring()
        val watch = RescueWatch(ledger, "the bundled yt-dlp 2026.12.6", onWanted = {})

        listOf("aaaaaaaaaaa", "bbbbbbbbbbb", "ccccccccccc").forEach { watch.observe(video(it), brokenYtDlp, null) }

        assertEquals(emptyList<String>(), ledger.retired)
    }

    @Test
    fun `a success while a rescue is in use does not withdraw the request`() {
        cache.wantRescue("earlier")

        watch.observe(video("aaaaaaaaaaa"), playable(), rescueInUse = "2026.12.20")

        assertNotNull(cache.rescueWanted())
    }
}
