package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.PictureCeiling
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream

class CastStreamServerFrameRateStepTest {

    private val port = TestPorts.free()
    private val host = FakeCastHost("http://pi:$port")
    private val tv = FakeCastTv(CastScreen.of("Chromecast Ultra"))
    private val probed = mutableListOf<String>()

    private val sixty = CastRung("https://rr.googlevideo.com/avc-60", 1080, "avc1.64002a", fps = 60)
    private val thirty = CastRung("https://rr.googlevideo.com/avc-30", 1080, "avc1.640028", fps = 30)
    private val seven = CastRung("https://rr.googlevideo.com/avc-720", 720, "avc1.64001f", fps = 30)

    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = host,
        tvs = tv,
        tools = null,
        port = port,
        upstream = { _, _ -> bytes() },
        probeRung = { rung ->
            probed += rung.url
            layoutOf(rung)
        },
    )

    @After
    fun tidy() = server.stopAll()

    private fun layoutOf(rung: CastRung) = StreamLayout(
        Container.MP4,
        rung.codec!!,
        ByteSpan(0, 219),
        ByteSpan(220, 4_000),
        width = rung.height * 16 / 9,
        height = rung.height,
    )

    private fun bytes(): UpstreamReply {
        val body = ByteArray(RANGE_BYTES)
        return UpstreamReply(PARTIAL, "video/mp4", "bytes 0-${body.size - 1}/$TOTAL", body.size.toLong()) {
            ByteArrayInputStream(body)
        }
    }

    private fun item() = CastItem(
        "yt",
        "https://rr.googlevideo.com/videoplayback?id=1",
        separateAudioUrl = "https://rr.googlevideo.com/audio",
        ladder = listOf(sixty, thirty, seven),
        durationMs = 6_000,
    )

    private fun open(): String {
        val url = server.urlFor(item())!!
        fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"), null)
        return url
    }

    @Test
    fun `a stall steps the same height down to 30 frames, and the re-send is held to that`() {
        open()
        assertEquals(sixty.url, probed.first())

        val step = server.stepDown("yt")

        assertNotNull(step)
        assertEquals(1080, step!!.toHeight)
        assertEquals(30, step.toFps)
        assertEquals("1080p30", step.toText)
        probed.clear()
        open()
        assertEquals(thirty.url, probed.first())
    }

    @Test
    fun `a second stall then gives up a height and keeps the 30 frame cap`() {
        open()
        server.stepDown("yt")
        open()

        val step = server.stepDown("yt")

        assertEquals(PictureCeiling(720, 30).text, step!!.toText)
        probed.clear()
        open()
        assertEquals(seven.url, probed.first())
    }

    @Test
    fun `at the lowest picture a stall has nowhere to go`() {
        open()
        server.stepDown("yt")
        open()
        server.stepDown("yt")
        open()

        assertNull(server.stepDown("yt"))
    }

    @Test
    fun `a fresh play of the same item forgets the step and starts at the top again`() {
        open()
        server.stepDown("yt")
        open()
        server.release("yt")
        probed.clear()

        open()

        assertEquals(sixty.url, probed.first())
    }

    private companion object {
        const val PARTIAL = 206
        const val RANGE_BYTES = 64
        const val TOTAL = 10_000
    }
}
