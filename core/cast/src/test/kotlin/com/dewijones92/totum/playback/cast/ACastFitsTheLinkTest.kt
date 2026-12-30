package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.PictureCeiling
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.concurrent.CopyOnWriteArrayList

class ACastFitsTheLinkTest {

    private val tv = CastScreen.of("OLED99Z94LA")
    private val page = tv.copy(switchesPicture = true)

    private val offered = listOf(
        rung(2160, "vp09.00.50.08", 12_000),
        rung(1080, "vp09.00.40.08", 3_000),
        rung(1080, "avc1.640028", 4_000),
        rung(720, "vp09.00.31.08", 1_500),
        rung(480, "vp09.00.30.08", 700),
        rung(360, "avc1.4d401e", 400),
    )
    private val rungs = CastRungs("film", onSent = {}, onFetching = {})

    private fun rung(height: Int, codec: String, kbps: Int) =
        CastRung("https://g/$height-${codec.take(4)}?dur=8.0&clen=${kbps * 1_000}", height, codec)

    private fun layoutOf(rung: CastRung, container: Container = Container.WEBM) = StreamLayout(
        container,
        rung.codec!!,
        ByteSpan(0, 219),
        ByteSpan(220, 4_000),
        width = rung.height * 16 / 9,
        height = rung.height,
    )

    private fun choose(screen: CastScreen, probe: (CastRung) -> StreamLayout = { layoutOf(it) }) =
        rungs.choose("https://g/flowing", offered, screen, probe = probe)

    private fun heights() = rungs.rungs.map { it.first.height }

    @Test
    fun `a page that changes the picture itself gets the lower ones of the same codec too`() {
        assertTrue(choose(page))

        assertEquals(listOf(2160, 1080, 720, 480), heights())
        assertTrue(rungs.rungs.all { it.first.codec!!.startsWith("vp09") })
        assertTrue(rungs.switches)
    }

    @Test
    fun `a TV still gets the one best picture`() {
        choose(tv)

        assertEquals(listOf(2160), heights())
        assertFalse(rungs.switches)
    }

    @Test
    fun `a lower picture that cannot be read or comes in another container is left out, the best stays`() {
        choose(page) { rung ->
            when (rung.height) {
                720 -> throw UnreadableLayout("made up")
                480 -> layoutOf(rung, Container.MP4)
                else -> layoutOf(rung)
            }
        }

        assertEquals(listOf(2160, 1080), heights())
    }

    @Test
    fun `a TV that stalls goes straight to the picture the measured speed carries`() {
        choose(tv)

        assertEquals("nothing measured: one down", PictureCeiling(1080), rungs.nextCeiling())
        assertEquals("fast enough: one down", PictureCeiling(1080), rungs.nextCeiling(measuredKbps = 50_000))
        assertEquals("slow: down to what fits", PictureCeiling(480), rungs.nextCeiling(measuredKbps = 1_000))
    }

    private val port = TestPorts.free()
    private val probed = CopyOnWriteArrayList<String>()
    private val watching = FakeCastTv(page)
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = FakeCastHost("http://phone:$port"),
        tvs = watching,
        tools = null,
        port = port,
        upstream = { _, _ -> UpstreamReply(200, "video/webm", null, 4) { ByteArrayInputStream(ByteArray(4)) } },
        probeRung = { rung ->
            probed += rung.url
            layoutOf(rung)
        },
    )

    @After
    fun tidy() = server.stopAll()

    private fun manifest(): String {
        val url = server.urlFor(
            CastItem(
                "yt",
                "https://rr.googlevideo.com/videoplayback?id=1",
                separateAudioUrl = "https://rr.googlevideo.com/audio",
                ladder = offered,
                durationMs = 8_000,
            ),
        )!!
        return String(fetchFrom(url.replace("http://phone:$port", "http://127.0.0.1:$port")).second)
    }

    @Test
    fun `the page's manifest offers every picture with what it takes, and a stall sends nothing again`() {
        val manifest = manifest()

        val heights = Regex("<Representation id=\"v\\d\"[^>]* height=\"(\\d+)\"").findAll(manifest)
        assertEquals(listOf("2160", "1080", "720", "480"), heights.map { it.groupValues[1] }.toList())
        assertTrue(manifest, manifest.contains("bandwidth=\"3000000\" width=\"1920\" height=\"1080\""))
        assertNull(server.stepDown("yt"))
    }

    @Test
    fun `a TV's manifest offers one, and a stall still sends the next one down`() {
        watching.screen = tv
        val manifest = manifest()

        assertEquals(1, Regex("<Representation id=\"v").findAll(manifest).count())
        assertNotNull(server.stepDown("yt"))
    }
}
