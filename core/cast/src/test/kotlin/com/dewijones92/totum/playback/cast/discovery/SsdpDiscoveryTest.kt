package com.dewijones92.totum.playback.cast.discovery

import com.dewijones92.totum.playback.cast.control.FakeRenderer
import com.dewijones92.totum.playback.cast.control.UpnpAnswer
import com.dewijones92.totum.playback.cast.control.UpnpHttp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import kotlin.concurrent.thread

class SsdpDiscoveryTest {

    @Test
    fun `buildSearchPacket emits a valid SSDP M-SEARCH for MediaRenderer`() {
        val text = String(SsdpDiscovery.buildSearchPacket(mxSeconds = 3), Charsets.US_ASCII)

        assertTrue(text, text.startsWith("M-SEARCH * HTTP/1.1\r\n"))
        assertTrue(text, text.contains("HOST: 239.255.255.250:1900\r\n"))
        assertTrue(text, text.contains("MAN: \"ssdp:discover\"\r\n"))
        assertTrue(text, text.contains("MX: 3\r\n"))
        assertTrue(text, text.contains("ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n"))
        val avText = String(
            SsdpDiscovery.buildSearchPacket(mxSeconds = 2, searchTarget = SsdpDiscovery.AV_TRANSPORT_ST),
            Charsets.US_ASCII,
        )
        assertTrue(avText, avText.contains("ST: urn:schemas-upnp-org:service:AVTransport:1\r\n"))
    }

    @Test
    fun `parseResponse extracts LOCATION, USN, and ST case-insensitively`() {
        val raw = "HTTP/1.1 200 OK\r\n" +
            "CACHE-CONTROL: max-age=1800\r\n" +
            "location: http://192.168.0.211:1285/desc.xml\r\n" +
            "ST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
            "Usn: uuid:abc-123::urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
            "\r\n"

        val parsed = SsdpDiscovery.parseResponse(raw)!!

        assertEquals("http://192.168.0.211:1285/desc.xml", parsed.location)
        assertEquals("uuid:abc-123::urn:schemas-upnp-org:device:MediaRenderer:1", parsed.usn)
        assertEquals("urn:schemas-upnp-org:device:MediaRenderer:1", parsed.st)
        assertNull(SsdpDiscovery.parseResponse("HTTP/1.1 200 OK\r\nST: something\r\n\r\n"))
    }

    @Test
    fun `scan collects unique SSDP replies, fetches descriptions, and filters to AVTransport renderers`() {
        FakeRenderer().use { renderer ->
            val nonRendererUrl = "http://127.0.0.1:${renderer.port}/router.xml"
            val http = object : UpnpHttp {
                private val delegate = com.dewijones92.totum.playback.cast.control.JdkUpnpHttp()
                override fun get(url: String): UpnpAnswer = if (url == nonRendererUrl) {
                    UpnpAnswer(
                        200,
                        """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device>""" +
                            """<friendlyName>Router</friendlyName><serviceList></serviceList></device></root>""",
                    )
                } else {
                    delegate.get(url)
                }

                override fun post(url: String, headers: Map<String, String>, body: String): UpnpAnswer =
                    delegate.post(url, headers, body)
            }

            DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { responder ->
                val serverThread = thread(isDaemon = true) {
                    val buf = ByteArray(2048)
                    val req = DatagramPacket(buf, buf.size)
                    responder.receive(req)
                    val replies = listOf(
                        "HTTP/1.1 200 OK\r\nLOCATION: ${renderer.descriptionUrl}\r\n" +
                            "USN: uuid:fake-renderer\r\nST: ${SsdpDiscovery.MEDIA_RENDERER_ST}\r\n\r\n",
                        // Duplicate location should be ignored.
                        "HTTP/1.1 200 OK\r\nLOCATION: ${renderer.descriptionUrl}\r\n" +
                            "USN: uuid:fake-renderer\r\nST: ${SsdpDiscovery.MEDIA_RENDERER_ST}\r\n\r\n",
                        // Non-AVTransport device should be filtered out.
                        "HTTP/1.1 200 OK\r\nLOCATION: $nonRendererUrl\r\n" +
                            "USN: uuid:router\r\nST: upnp:rootdevice\r\n\r\n",
                    )
                    replies.forEach { reply ->
                        val bytes = reply.toByteArray(Charsets.ISO_8859_1)
                        responder.send(DatagramPacket(bytes, bytes.size, req.address, req.port))
                    }
                }

                val found = SsdpDiscovery.scanTarget(
                    target = InetSocketAddress("127.0.0.1", responder.localPort),
                    timeoutMs = 400L,
                    http = http,
                    mxSeconds = 1,
                )!!
                serverThread.join(1_000)

                assertEquals(1, found.size)
                val device = found.single()
                assertEquals(DiscoveredProtocol.DLNA, device.protocol)
                assertEquals("Fake renderer", device.name)
                assertEquals("Fake", device.model)
                assertEquals("127.0.0.1", device.host)
                assertEquals(renderer.port, device.port)
                assertEquals(renderer.descriptionUrl, device.descriptionUrl)
                assertEquals("dlna-uuid:fake-renderer", device.id)
            }
        }
    }

    @Test
    fun `scanTarget invokes bindSocket hook on the SSDP socket and still succeeds when binding throws`() {
        FakeRenderer().use { renderer ->
            DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { responder ->
                responder.soTimeout = 100
                val running = java.util.concurrent.atomic.AtomicBoolean(true)
                val serverThread = thread(isDaemon = true) {
                    val buf = ByteArray(2048)
                    while (running.get()) {
                        val req = DatagramPacket(buf, buf.size)
                        val got = try {
                            responder.receive(req)
                            true
                        } catch (_: java.net.SocketTimeoutException) {
                            false
                        }
                        if (got) {
                            val reply = "HTTP/1.1 200 OK\r\nLOCATION: ${renderer.descriptionUrl}\r\n" +
                                "USN: uuid:bound-renderer\r\nST: ${SsdpDiscovery.MEDIA_RENDERER_ST}\r\n\r\n"
                            val bytes = reply.toByteArray(Charsets.ISO_8859_1)
                            responder.send(DatagramPacket(bytes, bytes.size, req.address, req.port))
                        }
                    }
                }

                val boundSockets = mutableListOf<DatagramSocket>()
                val openedUrls = mutableListOf<String>()
                val boundHttp = com.dewijones92.totum.playback.cast.control.JdkUpnpHttp(
                    openConnection = { url ->
                        openedUrls += url.toString()
                        url.openConnection() as java.net.HttpURLConnection
                    },
                )
                val foundBound = SsdpDiscovery.scanTarget(
                    target = InetSocketAddress("127.0.0.1", responder.localPort),
                    timeoutMs = 300L,
                    http = boundHttp,
                    mxSeconds = 1,
                    bindSocket = { socket -> boundSockets += socket },
                )!!
                val foundFallback = SsdpDiscovery.scanTarget(
                    target = InetSocketAddress("127.0.0.1", responder.localPort),
                    timeoutMs = 300L,
                    mxSeconds = 1,
                    bindSocket = { throw java.io.IOException("simulated bindSocket failure") },
                )!!
                running.set(false)
                serverThread.join(1_000)

                assertEquals(1, boundSockets.size)
                assertEquals(listOf(renderer.descriptionUrl), openedUrls)
                assertEquals(1, foundBound.size)
                assertEquals("Fake renderer", foundBound.single().name)
                assertEquals(1, foundFallback.size)
                assertEquals("Fake renderer", foundFallback.single().name)
            }
        }
    }

    @Test
    fun `a search that could not be made is not one that nobody answered`() {
        val nobodyThere = DatagramSocket(0, InetAddress.getByName("127.0.0.1")).use { silent ->
            SsdpDiscovery.scanTarget(InetSocketAddress("127.0.0.1", silent.localPort), timeoutMs = 50L)
        }
        val notMade = SsdpDiscovery.scanTarget(
            target = InetSocketAddress("127.0.0.1", 1900),
            timeoutMs = 50L,
            bindSocket = { socket -> socket.close() },
        )

        assertEquals(emptyList<DiscoveredDevice>(), nobodyThere)
        assertNull(notMade)
    }
}
