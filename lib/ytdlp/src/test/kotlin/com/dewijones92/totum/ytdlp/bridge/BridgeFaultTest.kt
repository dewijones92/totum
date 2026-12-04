package com.dewijones92.totum.ytdlp.bridge

import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.ChannelResult
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.VideoSearchResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BridgeFaultTest {

    private val url = HttpUrl.of("https://www.youtube.com/watch?v=abc")
    private val fault = IllegalStateException(
        "FileNotFoundError: [Errno 2] No usable temporary directory found in ['/data/cache/chaquopy/tmp']",
    )

    @Test
    fun `a fault in a download reads as a failed download, not a crash`() {
        val event = parseDownloadCompletion(url, bridgeFaultJson("download", fault)) { File(it) }

        val failed = (event as DownloadEvent.Failed).reason as ExtractionResult.Failure.Extractor
        assertTrue(failed.detail, failed.detail.startsWith("❌"))
        assertTrue(failed.detail, "download" in failed.detail)
        assertTrue(failed.detail, "No usable temporary directory" in failed.detail)
    }

    @Test
    fun `a fault in an extraction is a failure the caller already handles`() {
        val result = parseExtraction(url, bridgeFaultJson("extract", fault))

        assertTrue(result.toString(), result is ExtractionResult.Failure.Extractor)
    }

    @Test
    fun `a fault in a search or a channel read is a failure`() {
        assertTrue(parseSearch(bridgeFaultJson("search", fault)) is VideoSearchResult.Failure)
        assertTrue(parseChannel(url, bridgeFaultJson("channel", fault)) is ChannelResult.Failure)
    }

    @Test
    fun `a fault in a solve is an empty answer, as an unsolvable challenge already is`() {
        assertTrue(parseSolvedN(bridgeFaultJson("solve_n", fault)).isEmpty())
    }

    @Test
    fun `a fault reading the engine's state or warming a player is not an unreadable answer`() {
        assertFalse(parsePlayerWarmth(bridgeFaultJson("prepare_player", fault)).ok)
        assertEquals(parseEngineState("""{"ok":false}"""), parseEngineState(bridgeFaultJson("engine_state", fault)))
    }

    @Test
    fun `quotes, newlines and non-ASCII in the message survive as valid JSON`() {
        val awkward = RuntimeException("it said \"no\"\nline two \\ back’slash 😀")

        val event = parseDownloadCompletion(url, bridgeFaultJson("download", awkward)) { File(it) }

        val detail = ((event as DownloadEvent.Failed).reason as ExtractionResult.Failure.Extractor).detail
        assertTrue(detail, "it said \"no\"" in detail)
    }

    @Test
    fun `a very long message is cut so a failure reason stays a sentence`() {
        val long = RuntimeException("x".repeat(5_000))

        val detail = (
            (
                parseDownloadCompletion(
                    url,
                    bridgeFaultJson("download", long)
                ) { File(it) } as DownloadEvent.Failed
                )
                .reason as ExtractionResult.Failure.Extractor
            ).detail

        assertTrue("${detail.length} characters", detail.length < 600)
    }

    @Test
    fun `an error with no message still names its class`() {
        val detail = (
            (
                parseDownloadCompletion(url, bridgeFaultJson("download", NullPointerException())) { File(it) }
                    as DownloadEvent.Failed
                ).reason as ExtractionResult.Failure.Extractor
            ).detail

        assertTrue(detail, "NullPointerException" in detail)
    }

    @Test
    fun `a fault is not worded like anything the app treats as permanent or refused`() {
        val detail = (
            (
                parseDownloadCompletion(url, bridgeFaultJson("download", fault)) { File(it) }
                    as DownloadEvent.Failed
                ).reason as ExtractionResult.Failure.Extractor
            ).detail.lowercase()

        listOf("403", "forbidden", "not a bot", "unavailable", "ffmpeg exited", "members-only").forEach {
            assertFalse("the words '$it' would stop it being retried: $detail", it in detail)
        }
    }
}
