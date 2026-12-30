package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.sending.Reason
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import com.dewijones92.totum.domain.sending.Why
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.FileNotFoundException

class CastManifestFailureTest {

    private val port = TestPorts.free()
    private val host = FakeCastHost("http://pi:$port")
    private val tv = FakeCastTv()
    private var cannotRead: Exception = NoReadableTracks("a", "0 track(s): none; seekability unknown")
    private val server = CastStreamServer(
        engines = {
            object : AudioEngine by FakeAudioEngine() {
                override fun probe(): AudioProbe = throw cannotRead
            }
        },
        skipSilence = { false },
        host = host,
        tvs = tv,
        tools = null,
        port = port,
    )

    @After
    fun tidy() {
        server.stopAll()
    }

    private fun get(url: String) = fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"))

    @Test
    fun `a manifest that fails three times tells the user why, and its step is never ticked off`() {
        val url = server.urlFor(CastItem("a", "https://example.com/talk.mp3", listening = true))!!

        repeat(3) { assertEquals(502, get(url).first) }

        assertEquals(listOf<Pair<String, String?>>("a" to CastFailures.trackListAtTheEnd), tv.failures)
        val steps = tv.everythingTold.map { told -> told.steps.first { it.kind == StepKind.MADE_READY }.state }
        assertTrue("$steps", steps.last() is StepState.Failed)
        assertTrue("$steps", steps.none { it is StepState.Done })
    }

    @Test
    fun `two failures are not yet worth telling the user`() {
        val url = server.urlFor(CastItem("a", "https://example.com/talk.mp3", listening = true))!!

        repeat(2) { get(url) }

        assertTrue(tv.failures.isEmpty())
    }

    @Test
    fun `a file deleted after it was sent is said to be gone at once, and nobody sees its path or the error`() {
        val file = File.createTempFile("made-up", ".mp3")
        val url = server.urlFor(CastItem("a", file.path, listening = true))!!
        cannotRead = FileNotFoundException("${file.path}: open failed: ENOENT (No such file or directory)")
        assertTrue(file.delete())
        assertNull("nothing is told before it is asked for", whyNotMadeReady())

        assertEquals(502, get(url).first)

        assertEquals(listOf<Pair<String, String?>>("a" to "the file is no longer there"), tv.failures)
        assertEquals(Why(Reason.FILE_IS_GONE), whyNotMadeReady())
        assertEquals(listOf("a"), tv.filesGone)

        get(url)
        assertEquals("told each time, so a second try is given up too", listOf("a", "a"), tv.filesGone)
        assertEquals("and the notice comes once", 1, tv.failures.size)
    }

    @Test
    fun `a file that is there and cannot be read is not said to be gone`() {
        val file = File.createTempFile("made-up", ".mp3").apply { deleteOnExit() }
        val url = server.urlFor(CastItem("a", file.path, listening = true))!!
        cannotRead = FileNotFoundException("${file.path}: open failed: EACCES (Permission denied)")

        repeat(3) { get(url) }

        assertEquals(Why(Reason.CANNOT_BE_READ), whyNotMadeReady())
        assertEquals(emptyList<String>(), tv.filesGone)
    }

    private fun whyNotMadeReady(): Why? = tv.told.lastOrNull()?.steps
        ?.firstOrNull { it.kind == StepKind.MADE_READY }
        ?.let { (it.state as? StepState.Failed)?.why }
}
