package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ALiveStreamGoesAsHlsTest {

    private val asked = mutableListOf<Pair<String, String?>>()
    private var nowMs = PUBLISHED

    private fun box(name: String, bytes: Int = 4): ByteArray =
        byteArrayOf(0, 0, 0, (8 + bytes).toByte()) + name.toByteArray() + ByteArray(bytes) { 7 }

    private val head = box("ftyp") + box("moov", 20)
    private val piece = head + box("moof") + box("mdat", 40)

    private fun relay(manifest: String = manifest()) = LiveRelay("live", manifest, PUBLISHED, { nowMs }) { url, range ->
        asked += url to range
        UpstreamReply(200, "video/mp4", null, piece.size.toLong()) { piece.inputStream() }
    }

    private fun representation(id: Int, about: String, init: String = "") =
        """<Representation id="$id" $about>
<SegmentTemplate timescale="1000000" duration="5000000" startNumber="100" presentationTimeOffset="500000000" """ +
            """media="https://live.example/p?itag=$id&amp;a=1&amp;sq=${'$'}Number${'$'}">$init</SegmentTemplate>
</Representation>"""

    private fun set(mime: String, vararg inside: String) =
        """<AdaptationSet id="1" contentType="x" mimeType="$mime">
${inside.joinToString("\n")}
</AdaptationSet>"""

    private val vp9 = set(
        "video/webm",
        representation(1, "bandwidth=\"900\" codecs=\"vp9\" width=\"640\" height=\"360\""),
    )
    private val avc = set(
        "video/mp4",
        representation(2, "bandwidth=\"1000\" codecs=\"avc1.4d401e\" width=\"640\" height=\"360\" frameRate=\"30\""),
        representation(3, "bandwidth=\"4000\" codecs=\"avc1.640028\" width=\"1920\" height=\"1080\" frameRate=\"30\""),
    )
    private val aac = set("audio/mp4", representation(4, "bandwidth=\"128\" codecs=\"mp4a.40.2\""))

    private fun manifest(vararg sets: String = arrayOf(vp9, avc, aac)) =
        "<MPD type=\"static\"><Period id=\"0\">\n${sets.joinToString("\n")}\n</Period></MPD>"

    private fun text(reply: HttpReply): String {
        reply as HttpReply.Bytes
        assertEquals(200, reply.status)
        return String(reply.body)
    }

    @Test
    fun `the pictures and the sound HLS carries are listed, the best first, and no other`() {
        val master = text(relay().reply("live.m3u8")).lines()

        assertEquals(
            listOf(
                "#EXT-X-STREAM-INF:BANDWIDTH=4128,CODECS=\"avc1.640028,mp4a.40.2\"," +
                    "RESOLUTION=1920x1080,AUDIO=\"sound\"",
                "live/2.m3u8",
                "#EXT-X-STREAM-INF:BANDWIDTH=1128,CODECS=\"avc1.4d401e,mp4a.40.2\"," +
                    "RESOLUTION=640x360,AUDIO=\"sound\"",
                "live/1.m3u8",
            ),
            master.dropWhile { !it.startsWith("#EXT-X-STREAM-INF") }.filter { it.isNotEmpty() },
        )
        assertTrue("$master", master.any { it.startsWith("#EXT-X-MEDIA:TYPE=AUDIO") && it.contains("live/3.m3u8") })
        assertFalse("$master", master.any { it.contains("vp9") })
    }

    @Test
    fun `the list grows with the clock and stays a piece behind it, keeps its window and has no end`() {
        val relay = relay()
        val atFirst = text(relay.reply("live/2.m3u8")).lines()
        assertTrue("$atFirst", "#EXT-X-MEDIA-SEQUENCE:99" in atFirst)
        assertEquals(listOf("2/99.m4s", "2/100.m4s", "2/101.m4s"), atFirst.filter { it.endsWith(".m4s") })

        nowMs += 60_000
        val later = text(relay.reply("live/2.m3u8")).lines()

        assertTrue("$later", "#EXT-X-MEDIA-SEQUENCE:104" in later)
        assertEquals((104..113).map { "2/$it.m4s" }, later.filter { it.endsWith(".m4s") })
        assertTrue("$later", "#EXT-X-TARGETDURATION:5" in later)
        assertFalse("$later", later.any { it.contains("ENDLIST") || it.contains("PLAYLIST-TYPE") })
    }

    @Test
    fun `a piece in the list is the stream's own`() {
        val reply = relay().reply("live/2/105.m4s") as HttpReply.Stream

        assertEquals(200, reply.status)
        assertArrayEquals(piece, reply.open().readBytes())
        assertEquals("https://live.example/p?itag=3&a=1&sq=105", asked.single().first)
    }

    @Test
    fun `how it is put together comes from the head of the first piece, and is asked for once`() {
        val relay = relay()

        repeat(2) { assertArrayEquals(head, (relay.reply("live/2/init.mp4") as HttpReply.Bytes).body) }

        assertEquals(listOf("https://live.example/p?itag=3&a=1&sq=100" to null), asked)
    }

    @Test
    fun `or from its own part when the manifest names one`() {
        val own = representation(
            4,
            "bandwidth=\"128\" codecs=\"mp4a.40.2\"",
            "<Initialization sourceURL=\"https://live.example/p?itag=4&amp;a=1\" range=\"0-722\"/>",
        )

        relay(manifest(set("audio/mp4", own))).reply("live/0/init.mp4")

        assertEquals(listOf<Pair<String, String?>>("https://live.example/p?itag=4&a=1" to "bytes=0-722"), asked)
    }

    @Test
    fun `sound alone is a list of its own`() {
        val relay = relay().apply { soundOnly = true }

        val master = text(relay.reply("live.m3u8"))

        assertTrue(master, master.contains("CODECS=\"mp4a.40.2\"\nlive/3.m3u8"))
        assertFalse(master, master.contains("avc1"))
    }

    @Test
    fun `what HLS does not carry is not promised`() {
        assertNull(relay(manifest(vp9)).hls)
        assertFalse(relay(manifest(vp9, aac)).hls!!.hasPicture)
        assertNotNull(relay().hls)
        val nothing = relay(manifest(vp9)).reply("live.m3u8") as HttpReply.Bytes
        assertEquals(404, nothing.status)
        listOf("live/9.m3u8", "live/x.m3u8", "live/9/1.m4s", "live/9/init.mp4", "live/2/x.m4s").forEach {
            assertEquals(it, 404, (relay().reply(it) as HttpReply.Bytes).status)
        }
    }

    @Test
    fun `a head that is cut short is not taken for a whole one`() {
        assertNull(PieceHead.of(head))
        assertNull(PieceHead.of(byteArrayOf(0, 0, 0, 0, 1, 2, 3, 4)))
        assertNull(PieceHead.of(box("moof")))
        assertArrayEquals(head, PieceHead.of(piece))
    }

    private companion object {
        const val PUBLISHED = 1_000_000_000L
    }
}
