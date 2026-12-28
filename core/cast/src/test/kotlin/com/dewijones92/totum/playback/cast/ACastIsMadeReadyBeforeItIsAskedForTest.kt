package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class ACastIsMadeReadyBeforeItIsAskedForTest {

    private val port = TestPorts.free()
    private val probes = AtomicInteger()
    private val probed = AtomicInteger()
    private val fetches = AtomicInteger()
    private val probing = CountDownLatch(1)
    private val mayProbe = CountDownLatch(1)
    private val finished = CountDownLatch(1)

    private inner class SlowEngine(private val inner: AudioEngine = FakeAudioEngine()) : AudioEngine by inner {
        override fun probe(): AudioProbe {
            probes.incrementAndGet()
            probing.countDown()
            mayProbe.await(WAIT_S, TimeUnit.SECONDS)
            return inner.probe().also { probed.incrementAndGet() }
        }
    }

    private val server = CastStreamServer(
        engines = { SlowEngine() },
        skipSilence = { false },
        host = FakeCastHost("http://pi:$port"),
        tvs = FakeCastTv(),
        tools = null,
        port = port,
        probeRung = {
            fetches.incrementAndGet()
            throw IOException("not a real rung")
        },
        ahead = { work ->
            Thread {
                work()
                finished.countDown()
            }.start()
        },
    )

    @After
    fun tidy() {
        mayProbe.countDown()
        server.stopAll()
    }

    @Test
    fun `the sound is probed and ready before the TV asks for anything, and the request does not probe again`() {
        val url = server.urlFor(CastItem("talk", "https://example.com/talk.mp3", listening = true))!!

        assertTrue("probed with no request", probing.await(WAIT_S, TimeUnit.SECONDS))
        mayProbe.countDown()
        assertTrue("made ready with no request", finished.await(WAIT_S, TimeUnit.SECONDS))
        assertEquals("the probe had its answer before any request", 1, probed.get())
        val (status, _) = fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"), null)

        assertEquals(200, status)
        assertEquals(1, probes.get())
    }

    @Test
    fun `a cast let go while its sound is probed does not go on to look for its picture`() {
        val rung = CastRung("https://rr.googlevideo.com/avc-720", 720, "avc1.64001f")
        server.urlFor(
            CastItem(
                "film",
                "https://rr.googlevideo.com/videoplayback?id=1",
                separateAudioUrl = "https://rr.googlevideo.com/audio",
                ladder = listOf(rung),
                durationMs = 6_000,
            ),
        )
        assertTrue(probing.await(WAIT_S, TimeUnit.SECONDS))

        server.release("film")
        mayProbe.countDown()

        assertTrue(finished.await(WAIT_S, TimeUnit.SECONDS))
        assertEquals(0, fetches.get())
    }

    private companion object {
        const val WAIT_S = 10L
    }
}
