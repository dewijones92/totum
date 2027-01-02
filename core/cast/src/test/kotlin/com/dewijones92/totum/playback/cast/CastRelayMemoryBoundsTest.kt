package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.CastScreen
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.concurrent.CopyOnWriteArrayList

class CastRelayMemoryBoundsTest {

    private val port = TestPorts.free()
    private val host = FakeCastHost("http://pi:$port")
    private val tv = FakeCastTv(CastScreen.of("Chromecast Ultra"))
    private val scheduled = CopyOnWriteArrayList<() -> Unit>()

    @Volatile
    private var nowMs = 1_000L

    private val limits = RelayLimits(
        readAheadBytes = 256 * 1024,
        prefetchMinBytes = 0L,
        prefetchMaxBytes = 2_000L,
        heldMaxBytes = 2_000L,
        dropAfterMs = 10_000L,
    )

    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = host,
        tvs = tv,
        tools = null,
        port = port,
        upstream = { _, range -> replyFor(range) },
        probeRung = { rung ->
            StreamLayout(
                Container.MP4,
                rung.codec!!,
                ByteSpan(0, 219),
                ByteSpan(220, 400),
                width = rung.height * 16 / 9,
                height = rung.height,
            )
        },
        later = { _, work -> scheduled += work },
        now = { nowMs },
        relayLimits = limits,
    )

    @After
    fun tidy() = server.stopAll()

    private fun replyFor(range: String?): UpstreamReply {
        val ask = RangeAsk.parse(range)
        val first = (ask as? RangeAsk.Closed)?.first ?: 0L
        val last = minOf((ask as? RangeAsk.Closed)?.last ?: (TOTAL - 1), TOTAL - 1)
        val size = (last - first + 1).toInt().coerceAtLeast(1)
        val body = ByteArray(size) { (it % 251).toByte() }
        return UpstreamReply(Http.PARTIAL, "video/mp4", "bytes $first-$last/$TOTAL", body.size.toLong()) {
            ByteArrayInputStream(body)
        }
    }

    private fun item(id: String) = CastItem(
        id,
        "https://rr.googlevideo.com/videoplayback?id=$id",
        separateAudioUrl = "https://rr.googlevideo.com/audio?id=$id",
        ladder = listOf(CastRung("https://rr.googlevideo.com/avc-$id", 1080, "avc1.640028", fps = 30)),
        durationMs = 6_000,
    )

    private fun get(url: String, range: String? = null): Pair<Int, ByteArray> =
        fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port"), range)

    private fun waitFor(what: String, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + WAIT_MS
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) {
                "timed out waiting for $what; held=${server.heldRelayBytes()}"
            }
            Thread.sleep(10)
        }
    }

    @Test
    fun `serving a second relayed video evicts the first sessions buffers and bounds server total`() {
        val firstBase = server.urlFor(item("one"))!!.substringBeforeLast('/')
        val secondBase = server.urlFor(item("two"))!!.substringBeforeLast('/')

        assertEquals(Http.PARTIAL, get("$firstBase/video/r0.mp4", "bytes=0-1999").first)
        waitFor("first session prefetch") { server.heldRelayBytes() == 2_000L }

        assertEquals(Http.PARTIAL, get("$secondBase/video/r0.mp4", "bytes=0-1999").first)
        waitFor("second session prefetch") { server.heldRelayBytes() == 2_000L }
        assertTrue("server held=${server.heldRelayBytes()}", server.heldRelayBytes() <= limits.heldMaxBytes)
    }

    @Test
    fun `clearRelayBuffers release and stopAll release held relay memory`() {
        val base = server.urlFor(item("one"))!!.substringBeforeLast('/')
        assertEquals(Http.PARTIAL, get("$base/video/r0.mp4", "bytes=0-1999").first)
        waitFor("prefetch held") { server.heldRelayBytes() == 2_000L }

        server.clearRelayBuffers("one")
        assertEquals(0L, server.heldRelayBytes())

        assertEquals(Http.PARTIAL, get("$base/video/r0.mp4", "bytes=2000-3999").first)
        waitFor("prefetch held again") { server.heldRelayBytes() == 2_000L }

        server.release("one")
        assertEquals(0L, server.heldRelayBytes())

        val secondBase = server.urlFor(item("two"))!!.substringBeforeLast('/')
        assertEquals(Http.PARTIAL, get("$secondBase/video/r0.mp4", "bytes=0-1999").first)
        waitFor("second prefetch held") { server.heldRelayBytes() == 2_000L }

        server.stopAll()
        assertEquals(0L, server.heldRelayBytes())
    }

    @Test
    fun `heartbeat trims stale relay buffers after dropAfterMs`() {
        val base = server.urlFor(item("one"))!!.substringBeforeLast('/')
        assertEquals(Http.PARTIAL, get("$base/video/r0.mp4", "bytes=0-1999").first)
        waitFor("prefetch held") { server.heldRelayBytes() == 2_000L }

        nowMs += 15_000L
        val pending = scheduled.toList()
        scheduled.clear()
        pending.forEach { it() }

        assertEquals(0L, server.heldRelayBytes())
    }

    private companion object {
        const val TOTAL = 20_000L
        const val WAIT_MS = 5_000L
    }
}
