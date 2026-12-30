package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.HttpRequest
import com.dewijones92.totum.playback.cast.control.Didl
import com.dewijones92.totum.playback.cast.tv.TvFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WhatIsSentTest {
    private fun by(vararg headers: Pair<String, String>) =
        senderOf(HttpRequest("POST", "/", headers.toMap(), "10.0.0.5")).name

    @Test
    fun `the title, the kind and who made it come from the description`() {
        val about = Didl.item("A \"film\" & more", "http://10.0.0.5/1", Didl.protocolInfo("Video/MP4"), Didl.VIDEO)
            .replace("<upnp:class>", "<dc:creator>Somebody</dc:creator><upnp:class>")

        val item = SentItem.read("http://10.0.0.5/1", about)

        assertEquals("A \"film\" & more", item.title)
        assertEquals("Somebody", item.by)
        assertEquals("video/mp4", item.mime)
        assertNull(item.trouble)
    }

    @Test
    fun `with no description, or one that is no XML, it is called by its file`() {
        assertEquals("A film.mp4", SentItem.read("http://10.0.0.5/films/A%20film.mp4?x=1", "").title)
        assertEquals("a.mp4", SentItem.read("http://10.0.0.5/a.mp4", "not XML <").title)
        assertNull(SentItem.read("http://10.0.0.5/a.mp4", "").mime)
        assertNull(SentItem.read("https://films.example/a.mp4", "").trouble)
    }

    @Test
    fun `only the web is an address`() = listOf(
        "file:///sdcard/a.mp4", "content://media/1", "rtsp://10.0.0.5/a", "javascript:alert(1)", "http:///a", "",
        "intent://a#Intent;end", "http://10.0.0.5/a\r\nX: 1", "http://10.0.0.5/" + "a".repeat(9_000),
    ).forEach { url ->
        val item = SentItem.read(url, "")

        assertEquals(url, TvFailure.Kind.NOT_TAKEN, item.trouble?.kind)
        assertEquals(url, Refusal.ADDRESS, item.refusal)
    }

    @Test
    fun `what was sent is not written to the log`() {
        assertTrue("private" !in SentItem.read("http://10.0.0.5/private.mp4", "").toString())
    }

    @Test
    fun `a device is called what it says it is`() {
        assertEquals("The laptop", by("friendlyname.dlna.org" to "The laptop"))
        assertEquals("Model 7", by("user-agent" to "Dalvik/2.1.0 (Linux; U; Android 14; Model 7 Build/AB1)"))
        assertEquals("SomeCaster", by("user-agent" to "Linux/6.1 UPnP/1.0 SomeCaster/3.2"))
        assertEquals("A device", by("user-agent" to "okhttp/4.12.0"))
        assertEquals("A device", by())
        assertEquals(40, by("friendlyname.dlna.org" to "x".repeat(500)).length)
    }

    @Test
    fun `the list follows the decoders, and wav needs none`() {
        assertEquals("http-get:*:audio/wav:*", WhatItPlays.sink(emptySet()).substringBefore(','))
        assertTrue("image" !in WhatItPlays.sink(setOf("video/avc", "video/hevc", "audio/opus")))
        assertTrue("http-get:*:video/webm:*" in WhatItPlays.sink(setOf("video/x-vnd.on2.vp9")))
        assertTrue("mpegurl" !in WhatItPlays.sink(setOf("video/x-vnd.on2.vp9")))
        assertTrue("http-get:*:audio/flac:*" in WhatItPlays.sink(setOf("AUDIO/FLAC")))
    }

    @Test
    fun `a TV with its own sound decoder takes the files that hold that sound`() {
        val taken = WhatItPlays.sink(setOf("audio/true-hd", "audio/alac", "audio/ac3")).split(',')

        listOf("audio/x-matroska", "audio/mp4", "audio/ac3").forEach { assertTrue(it, "http-get:*:$it:*" in taken) }
        assertTrue(taken.none { "video/" in it })
    }
}
