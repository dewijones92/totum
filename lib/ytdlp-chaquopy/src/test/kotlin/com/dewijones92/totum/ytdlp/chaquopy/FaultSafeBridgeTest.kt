package com.dewijones92.totum.ytdlp.chaquopy

import com.chaquo.python.PyException
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.HttpUrl
import com.dewijones92.totum.ytdlp.DownloadEvent
import com.dewijones92.totum.ytdlp.ExtractionResult
import com.dewijones92.totum.ytdlp.bridge.parseDownloadCompletion
import com.dewijones92.totum.ytdlp.bridge.parseExtraction
import kotlinx.coroutines.CancellationException
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

class FaultSafeBridgeTest {

    private val logged = mutableListOf<Triple<Diag.Level, String, String>>()
    private var previous: Diag.Sink = Diag.sink
    private val url = HttpUrl.of("https://www.youtube.com/watch?v=abc")
    private val noTempDir = PyException(
        "FileNotFoundError: [Errno 2] No usable temporary directory found in ['/data/cache/chaquopy/tmp']",
    )

    @Before
    fun captureDiag() {
        previous = Diag.sink
        Diag.sink = Diag.Sink { level, tag, message, _ -> logged += Triple(level, tag, message) }
    }

    @After
    fun restoreDiag() {
        Diag.sink = previous
    }

    private fun bridge(transport: (String, Array<out Any?>) -> String?) =
        FaultSafeBridge(BridgeTransport { function, args -> transport(function, args) })

    @Test
    fun `an answer from Python is handed back untouched`() {
        val answer = bridge { _, _ -> """{"ok":true}""" }.call("extract", "u")

        assertEquals("""{"ok":true}""", answer)
    }

    @Test
    fun `the function name and its arguments reach the transport`() {
        var seen: Pair<String, List<Any?>>? = null

        bridge { function, args -> "{}".also { seen = function to args.toList() } }.call("search", "jazz", 5)

        assertEquals("search" to listOf<Any?>("jazz", 5), seen)
    }

    @Test
    fun `None from Python is an empty answer, not a null`() {
        assertEquals("", bridge { _, _ -> null }.call("configure_js_runtime", "path"))
    }

    @Test
    fun `a Python error in a download becomes a failed download`() {
        val answer = bridge { _, _ -> throw noTempDir }.call("download", "u")

        val event = parseDownloadCompletion(url, answer) { File(it) }

        val reason = (event as DownloadEvent.Failed).reason as ExtractionResult.Failure.Extractor
        assertTrue(reason.detail, reason.detail.startsWith("❌"))
        assertTrue(reason.detail, "No usable temporary directory" in reason.detail)
    }

    @Test
    fun `a Python error in an extraction becomes a failed extraction`() {
        val answer = bridge { _, _ -> throw noTempDir }.call("extract", "u")

        assertTrue(parseExtraction(url, answer) is ExtractionResult.Failure.Extractor)
    }

    @Test
    fun `every Python error is logged with its function and the Python error`() {
        bridge { _, _ -> throw noTempDir }.call("download", "u")

        val line = logged.single { it.first == Diag.Level.WARN }.third
        assertTrue(line, line.contains("dewidebug"))
        assertTrue(line, line.contains("download"))
        assertTrue(line, line.contains("No usable temporary directory"))
    }

    @Test
    fun `a Kotlin error is not a Python error and still escapes`() {
        try {
            bridge { _, _ -> throw IllegalStateException("a bug in our own code") }.call("download", "u")
            fail("a Kotlin bug must not be reported as a Python failure")
        } catch (expected: IllegalStateException) {
            assertEquals("a bug in our own code", expected.message)
        }
    }

    @Test
    fun `a cancellation is never turned into a failure`() {
        try {
            bridge { _, _ -> throw CancellationException("navigated away") }.call("extract", "u")
            fail("cancelling must stay a cancellation")
        } catch (expected: CancellationException) {
            assertEquals("navigated away", expected.message)
        }
    }
}
