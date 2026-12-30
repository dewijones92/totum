package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.discovery.SsdpDiscovery
import com.dewijones92.totum.playback.cast.tv.TV_ID
import com.dewijones92.totum.playback.cast.tv.eventually
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.InetSocketAddress

class TvIsFoundTest {
    private val words = SsdpWords("an-id", listOf(SsdpDiscovery.AV_TRANSPORT_ST))

    private fun looksAt(port: Int): List<DiscoveredDevice> =
        SsdpDiscovery.scanTarget(InetSocketAddress("127.0.0.1", port), timeoutMs = 1_800, mxSeconds = 1)
            ?: error("the search could not be made")

    private fun search(what: String, man: String = "\"ssdp:discover\"", mx: String = "MX: 3\r\n") =
        "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: $man\r\n${mx}ST: $what\r\n\r\n"

    @Test
    fun `a Totum phone's own search finds the TV, by its name, once`() = TvAmongOtherApps().use { tv ->
        val found = looksAt(tv.renderer.foundAt).single()

        assertEquals("A test TV", found.name)
        assertEquals(DiscoveredProtocol.DLNA, found.protocol)
        assertEquals(tv.address, found.descriptionUrl)
        assertTrue(found.id, found.isTheRendererOf(TV_ID))
        assertFalse(found.isTheRendererOf("another-tv"))
    }

    @Test
    fun `it is still found after the network was away, and no more once it is switched off`() {
        TvAmongOtherApps().use { tv ->
            val before = tv.renderer.foundAt
            tv.renderer.networkIsBack()
            eventually("it listens anew") { tv.renderer.foundAt.let { it > 0 && it != before } }
            val port = tv.renderer.foundAt
            assertEquals(1, looksAt(port).size)

            tv.renderer.stop()

            assertEquals(emptyList<DiscoveredDevice>(), looksAt(port))
        }
    }

    @Test
    fun `a search for everything gets every name, and one for something else gets nothing`() {
        assertEquals(words.names, words.wantedBy(search("ssdp:all"))?.matching)
        assertEquals(listOf("uuid:an-id"), words.wantedBy(search("uuid:an-id"))?.matching)
        assertNull(words.wantedBy(search("urn:schemas-upnp-org:device:MediaServer:1")))
        assertNull(words.wantedBy(search("ssdp:all", man = "\"something\"")))
        assertNull(words.wantedBy("NOTIFY * HTTP/1.1\r\nNT: ssdp:all\r\n\r\n"))
        assertNull(words.wantedBy(""))
    }

    @Test
    fun `it takes no longer than five seconds to answer, whatever it is told`() {
        assertEquals(3_000L, words.wantedBy(search("ssdp:all"))?.longestMs)
        assertEquals(5_000L, words.wantedBy(search("ssdp:all", mx = "MX: 99999\r\n"))?.longestMs)
        assertEquals(0L, words.wantedBy(search("ssdp:all", mx = "MX: -4\r\n"))?.longestMs)
        assertEquals(0L, words.wantedBy(search("ssdp:all", mx = ""))?.longestMs)
    }

    @Test
    fun `it says that it is here, where, and goodbye`() {
        val here = words.here("upnp:rootdevice", InetAddress.getByName("10.0.0.20"), 8767).decodeToString()
        val gone = words.gone("uuid:an-id").decodeToString()

        assertTrue(here, here.startsWith("NOTIFY * HTTP/1.1\r\n") && here.endsWith("\r\n\r\n"))
        listOf(
            "LOCATION: http://10.0.0.20:8767/description.xml",
            "NTS: ssdp:alive",
            "USN: uuid:an-id::upnp:rootdevice",
            "CACHE-CONTROL: max-age=1800",
        ).forEach { assertTrue("$it in $here", "\r\n$it\r\n" in here) }
        assertTrue(gone, "NTS: ssdp:byebye\r\nUSN: uuid:an-id\r\n" in gone)
    }
}
