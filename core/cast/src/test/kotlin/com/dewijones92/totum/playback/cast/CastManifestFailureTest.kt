package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.sending.StepKind
import com.dewijones92.totum.domain.sending.StepState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CastManifestFailureTest {

    private val port = TestPorts.free()
    private val host = FakeCastHost("http://pi:$port")
    private val tv = FakeCastTv()
    private val server = CastStreamServer(
        engines = {
            object : AudioEngine by FakeAudioEngine() {
                override fun probe(): AudioProbe =
                    throw NoReadableTracks("a", "0 track(s): none; seekability unknown")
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
}
