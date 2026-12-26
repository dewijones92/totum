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

    @Test
    fun `the class is one the standard names, for a film and for a song`() {
        fun classOf(picture: Boolean) = sent("Zog", picture).first.only("item").only("class").textContent

        assertEquals("object.item.videoItem", classOf(picture = true))
        assertEquals("object.item.audioItem.musicTrack", classOf(picture = false))
    }
}
