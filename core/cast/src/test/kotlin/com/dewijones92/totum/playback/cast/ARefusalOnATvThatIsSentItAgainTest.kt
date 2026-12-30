package com.dewijones92.totum.playback.cast

import com.dewijones92.totum.common.testing.TestPorts
import com.dewijones92.totum.domain.CastScreen
import com.dewijones92.totum.domain.VideoCodecFamily
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.Reason
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

/** A Chromecast and the page on a PC are sent the item again and again, and not a file way by way. */
class ARefusalOnATvThatIsSentItAgainTest {

    private val port = TestPorts.free()
    private val both = setOf(VideoCodecFamily.VP9, VideoCodecFamily.AVC)
    private val tv = FakeCastTv(CastScreen("Odd TV", both, 1080, known = true))
    private var atTheSource = 206
    private val server = CastStreamServer(
        engines = { FakeAudioEngine() },
        skipSilence = { false },
        host = FakeCastHost("http://pi:$port"),
        tvs = tv,
        tools = null,
        port = port,
        upstream = { _, _ -> bytes() },
        probeRung = ::layoutOf,
        later = { _, _ -> },
        atTheSource = { _, _ -> bytes(atTheSource) },
    )

    @After
    fun tidy() = server.stopAll()

    private fun layoutOf(rung: CastRung): StreamLayout = StreamLayout(
        if (rung.codec!!.startsWith("vp")) Container.WEBM else Container.MP4,
        rung.codec!!,
        ByteSpan(0, 219),
        ByteSpan(220, 4_000),
        width = rung.height * 16 / 9,
        height = rung.height,
    )

    private fun bytes(status: Int = 206) = UpstreamReply(status, "video/webm", "bytes 0-63/10000", 64) {
        ByteArrayInputStream(ByteArray(64))
    }

    private val item = CastItem(
        "yt",
        "https://rr.googlevideo.com/videoplayback?id=1",
        separateAudioUrl = "https://rr.googlevideo.com/audio",
        ladder = listOf(
            CastRung("https://rr.googlevideo.com/vp9", 1080, "vp09.00.40.08"),
            CastRung("https://rr.googlevideo.com/avc", 1080, "avc1.64001e"),
            CastRung("https://rr.googlevideo.com/low", 720, "avc1.64001e"),
        ),
        durationMs = 6_000,
    )

    private fun sentAndAskedFor(): String {
        val url = checkNotNull(server.urlFor(item))
        return String(fetchFrom(url.replace("http://pi:$port", "http://127.0.0.1:$port")).second)
    }

    @Test
    fun `another version goes, then its sound alone, and then it ends`() {
        val sent = mutableListOf<String?>()
        val pictures = mutableListOf<String>()
        repeat(6) {
            pictures += sentAndAskedFor()
            sent += server.refusedThere("yt")
        }

        val soundAlone = sent.indexOf("sound only")
        assertTrue("$sent", soundAlone in 1..3)
        assertTrue("$sent", sent.drop(soundAlone + 1).first() == null)
        assertTrue(pictures.first(), "vp09" in pictures.first())
        assertFalse(pictures[1], "vp09" in pictures[1])
        assertFalse(pictures[soundAlone + 1], "video/" in pictures[soundAlone + 1])
    }

    @Test
    fun `the card says that its sound goes alone, and that it was refused`() {
        while (sentAndAskedFor().isNotEmpty() && server.refusedThere("yt") != "sound only") Unit
        sentAndAskedFor()

        val told = tv.told.single { it.itemId == "yt" }
        assertEquals(Reason.REFUSED, (told.picture as Part.LeftOut).why.reason)
        assertTrue(told.tried.isNotEmpty())
    }

    @Test
    fun `a TV that fetched nothing, and a source that went away, are no refusal`() {
        server.urlFor(item)
        assertNull("nothing was fetched", server.refusedThere("yt"))

        sentAndAskedFor()
        atTheSource = 503
        assertNull("the source is gone", server.refusedThere("yt"))
        atTheSource = 206
        assertNotNull(server.refusedThere("yt"))
        assertNull("not from here", server.refusedThere("another"))
    }

    @Test
    fun `an address that ran out is known at the source, also where the beginning is still held here`() {
        assertNull("nothing is sent", server.sourceTrouble("yt"))
        sentAndAskedFor()
        assertNull(server.sourceTrouble("yt"))

        atTheSource = 403

        assertEquals(Reason.ADDRESS_RAN_OUT, server.sourceTrouble("yt")?.reason)
        assertNull("and no refusal", server.refusedThere("yt"))
    }

    @Test
    fun `sent again for a boost its sound still goes alone, and started afresh it has a picture again`() {
        while (sentAndAskedFor().isNotEmpty() && server.refusedThere("yt") != "sound only") Unit
        assertFalse("mimeType=\"video/" in sentAndAskedFor())

        repeat(2) {
            server.sameAgain("yt")
            assertFalse("boost $it", "mimeType=\"video/" in sentAndAskedFor())
        }

        assertTrue("mimeType=\"video/" in sentAndAskedFor())
    }
}
