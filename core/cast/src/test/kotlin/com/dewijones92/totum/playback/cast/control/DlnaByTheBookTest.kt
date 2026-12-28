package com.dewijones92.totum.playback.cast.control

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.net.URI

class DlnaByTheBookTest {

    private val renderer = FakeRenderer()

    @After
    fun tidy() = renderer.close()

    private fun sent(title: String, picture: Boolean): Pair<Element, FakeRenderer.Call> {
        val control = DlnaControl(renderer.descriptionUrl, "Fake", polls = false)
        assertTrue(runSuspend { control.reachable() })
        control.load("http://phone:8765/c/a%20b/hls.m3u8?x=1&y=2", "application/vnd.apple.mpegurl", title, 0, picture)
        val call = renderer.last("SetAVTransportURI")
        return UpnpXml.parse(call.args.getValue("CurrentURIMetaData")).documentElement to call
    }

    private fun Element.only(name: String): Element = UpnpXml.all(this, name).single()

    @Test
    fun `the item has every part the standard asks for, in the standard's own namespaces`() {
        val (root, call) = sent("Zog & the <Flying> Doctors", picture = true)

        assertEquals("urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/", root.namespaceURI)
        assertEquals("DIDL-Lite", root.localName)
        val item = root.only("item")
        assertTrue(item.getAttribute("id").isNotEmpty())
        assertTrue(item.getAttribute("parentID").isNotEmpty())
        assertTrue(item.getAttribute("restricted") in setOf("0", "1"))
        assertEquals("http://purl.org/dc/elements/1.1/", item.only("title").namespaceURI)
        assertEquals("Zog & the <Flying> Doctors", item.only("title").textContent)
        assertEquals("urn:schemas-upnp-org:metadata-1-0/upnp/", item.only("class").namespaceURI)
        assertEquals(
            "the title comes first, then the class, then what to fetch",
            listOf("title", "class", "res"),
            UpnpXml.children(item).map { it.localName },
        )
        assertEquals("one instance, the first", "0", call.args["InstanceID"])
    }

    @Test
    fun `what to fetch is the same address twice, and is described by four fields`() {
        listOf(true, false).forEach { picture ->
            val (root, call) = sent("Zog", picture)
            val res = root.only("item").only("res")

            assertEquals(call.args["CurrentURI"], res.textContent)
            assertTrue(URI(res.textContent).isAbsolute)
            val fields = res.getAttribute("protocolInfo").split(":")
            assertEquals(4, fields.size)
            assertEquals(listOf("http-get", "*"), fields.take(2))
            assertTrue(fields[2], fields[2].matches(Regex("""[a-z]+/[\w.+-]+""", RegexOption.IGNORE_CASE)))
        }
    }

    private val film = FileFacts(FileKind("video/x-matroska", "hvc1"), bytes = 5_000_000_000, durationMs = 3_725_040)

    private fun resOf(file: FileFacts?): Element {
        val control = DlnaControl(renderer.descriptionUrl, "Fake", polls = false)
        assertTrue(runSuspend { control.reachable() })
        control.load(CastLoad("http://phone/c/a/original.mkv", "video/x-matroska", "The Paper Boat", 0, true, file))
        val didl = renderer.last("SetAVTransportURI").args.getValue("CurrentURIMetaData")
        return UpnpXml.parse(didl).documentElement.only("item").only("res")
    }

    @Test
    fun `a whole file says its length, its size, and that any part of it can be asked for`() {
        val res = resOf(film)

        assertEquals("5000000000", res.getAttribute("size"))
        assertEquals("1:02:05.040", res.getAttribute("duration"))
        val (type, features) = res.getAttribute("protocolInfo").split(":").drop(2)
        assertEquals("video/x-matroska", type)
        val named = features.split(";").associate { it.substringBefore('=') to it.substringAfter('=') }
        assertEquals("by bytes, not by time", "01", named["DLNA.ORG_OP"])
        assertEquals("not converted", "0", named["DLNA.ORG_CI"])
        assertTrue(named.getValue("DLNA.ORG_FLAGS").matches(Regex("[0-9A-F]{8}0{24}")))
        assertTrue("no profile is guessed", "DLNA.ORG_PN" !in named)
    }

    @Test
    fun `a file whose length in time is not known does not guess one`() {
        val res = resOf(film.copy(durationMs = null))

        assertEquals("", res.getAttribute("duration"))
        assertEquals("5000000000", res.getAttribute("size"))
    }

    @Test
    fun `what is made on the way promises no size, no length and no jumps by bytes`() {
        val res = resOf(null)

        assertEquals("", res.getAttribute("size"))
        assertEquals("", res.getAttribute("duration"))
        assertTrue(res.getAttribute("protocolInfo").endsWith(":*"))
    }

    @Test
    fun `the class is one the standard names, for a film and for a song`() {
        fun classOf(picture: Boolean) = sent("Zog", picture).first.only("item").only("class").textContent

        assertEquals("object.item.videoItem", classOf(picture = true))
        assertEquals("object.item.audioItem.musicTrack", classOf(picture = false))
    }

    @Test
    fun `subtitles beside a film are a second resource, and the film stays the first`() {
        val control = DlnaControl(renderer.descriptionUrl, "Fake", polls = false)
        assertTrue(runSuspend { control.reachable() })
        val beside = SubtitlesBeside("http://phone/c/a/subtitles.srt?a=1&b=2", "text/srt", "cy")
        control.load(CastLoad("http://phone/c/a/o.mkv", film.kind.type, "A film", 0, true, film, subtitles = beside))

        val didl = renderer.last("SetAVTransportURI").args.getValue("CurrentURIMetaData")
        val item = UpnpXml.parse(didl).documentElement.only("item")
        val resources = UpnpXml.all(item, "res")
        assertEquals(listOf("http://phone/c/a/o.mkv", beside.url), resources.map { it.textContent })
        assertEquals("http-get:*:text/srt:*", resources[1].getAttribute("protocolInfo"))
        assertEquals(beside.url, item.only("CaptionInfoEx").textContent)
    }

    @Test
    fun `a photo is an image item that is fetched all at once`() {
        val control = DlnaControl(renderer.descriptionUrl, "Fake", polls = false)
        assertTrue(runSuspend { control.reachable() })
        val photo = FileFacts(FileKind("image/jpeg"), bytes = 90_000)
        control.load(CastLoad("http://phone/c/a/original.jpg", "image/jpeg", "A boat", 0, true, photo))

        val didl = renderer.last("SetAVTransportURI").args.getValue("CurrentURIMetaData")
        val item = UpnpXml.parse(didl).documentElement.only("item")
        assertEquals("object.item.imageItem.photo", item.only("class").textContent)
        assertTrue("DLNA.ORG_FLAGS=00F0" in item.only("res").getAttribute("protocolInfo"))
    }
}
