package com.dewijones92.totum.playback.cast.tv.dlna

import com.dewijones92.totum.playback.cast.control.DlnaControl
import com.dewijones92.totum.playback.cast.control.UpnpDevice
import com.dewijones92.totum.playback.cast.control.UpnpFault
import com.dewijones92.totum.playback.cast.control.UpnpXml
import com.dewijones92.totum.playback.cast.tv.TvDoor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class TvRendererByTheBookTest {
    private val tv = TvAmongOtherApps(FRIEND)
    private val friend = AnotherDevice(FRIEND, tv)

    @After
    fun close() = tv.close()

    private fun device() = UpnpDevice.parse(friend.get(tv.address).body, tv.address)

    private fun described(service: String): Element =
        UpnpXml.parse(friend.get("http://127.0.0.1:${tv.port}/$service/scpd.xml").body).documentElement

    private fun Element.said(name: String) = UpnpXml.first(this, name)!!.textContent

    private fun Element.arguments(direction: String) =
        UpnpXml.all(this, "argument").filter { it.said("direction") == direction }.map { it.said("name") }

    private fun code(work: () -> Unit): Int? = try {
        work()
        null
    } catch (e: UpnpFault) {
        e.code
    }

    @Test
    fun `it says who it is and has the three services of a renderer`() {
        val device = device()

        assertEquals("A test TV", device.friendlyName)
        assertEquals("Totum TV", device.model)
        assertEquals(REQUIRED.keys, device.services.map { it.type.split(':')[3] }.toSet())
        assertTrue(rendererIdOf("tv-for-tests") in friend.get(tv.address).body)
    }

    @Test
    fun `every service describes each action the standard requires, and no variable that is not there`() =
        REQUIRED.forEach { (service, required) ->
            val described = described(service)
            val actions = UpnpXml.all(described, "action").map { UpnpXml.children(it).first().textContent }
            val variables = UpnpXml.all(described, "stateVariable").map { it.said("name") }
            val related = UpnpXml.all(described, "relatedStateVariable").map { it.textContent }

            assertEquals("$service misses", emptyList<String>(), required - actions.toSet())
            assertEquals("$service names without a description", emptyList<String>(), related - variables.toSet())
        }

    @Test
    fun `every question is answered with exactly what its description promises`() {
        friend.plays()
        val given = mapOf("InstanceID" to "0", "Channel" to "Master", "ConnectionID" to "0")
        var asked = 0
        REQUIRED.keys.forEach { service ->
            UpnpXml.all(described(service), "action").filter { it.arguments("out").isNotEmpty() }.forEach { action ->
                val name = action.said("name")
                val takes = action.arguments("in").map { it to given.getValue(it) }.toTypedArray()

                assertEquals(name, action.arguments("out"), friend.call(service, name, *takes).keys.toList())
                asked++
            }
        }
        assertTrue("asked $asked", asked >= 12)
    }

    @Test
    fun `a call that is wrong is told how`() {
        friend.plays()
        val transport = UpnpDevice.AV_TRANSPORT

        val codes = listOf(
            Refusal.INVALID_ACTION to { friend.transport("Record") },
            Refusal.INVALID_ARGS to { friend.transport("Play") },
            Refusal.INSTANCE to { friend.call(transport, "Stop", "InstanceID" to "7") },
            Refusal.SPEED to { friend.transport("Play", "Speed" to "2") },
            Refusal.SEEK_MODE to { friend.transport("Seek", "Unit" to "X_FRAME", "Target" to "3") },
            Refusal.SEEK_TARGET to { friend.transport("Seek", "Unit" to "REL_TIME", "Target" to "soon") },
            Refusal.SEEK_TARGET to { friend.transport("Next") },
            Refusal.INVALID_ARGS to { friend.rendering("SetVolume", "DesiredVolume" to "loud") },
        )

        codes.forEach { (refusal, work) -> assertEquals("$refusal", refusal.code, code { work() }) }
        assertEquals("PLAYING", friend.state)
    }

    @Test
    fun `with nothing sent there is nothing to play`() {
        assertEquals("NO_MEDIA_PRESENT", friend.state)
        assertEquals(Refusal.NO_TRANSITION.code, code { friend.transport("Play", "Speed" to "1") })
        assertEquals(null, code { friend.transport("Stop") })
    }

    @Test
    fun `a web page in a browser cannot steer it`() {
        val path = "/AVTransport/control"
        val action = mapOf("SOAPACTION" to "\"urn:schemas-upnp-org:service:AVTransport:1#Stop\"")

        assertEquals(403, friend.ask("POST", path, action, "<a/>", host = "a-page.example").status)
        assertEquals(403, friend.ask("POST", path, body = "<a/>").status)
        assertEquals(403, friend.ask("GET", "/description.xml", host = "a-page.example:8767").status)
        val before = friend.ask("OPTIONS", path)
        assertFalse("${before.headers}", before.headers.keys.any { it.startsWith("access-control") })
    }

    @Test
    fun `a request is read only up to its bound`() {
        val action = mapOf("SOAPACTION" to "\"urn:schemas-upnp-org:service:AVTransport:1#Stop\"")
        val path = "/AVTransport/control"

        val tooLong = "Content-Length" to "${RendererPort.MOST_BODY + 1}"
        assertEquals(413, friend.ask("POST", path, action + tooLong).status)
        assertEquals(411, friend.ask("POST", path, action + ("Content-Length" to "")).status)
        val nonsense = friend.ask("POST", path, action, "<!DOCTYPE a [<!ENTITY b \"c\">]><a>&b;</a>")
        assertEquals(500, nonsense.status)
        assertTrue(nonsense.body, "<errorCode>402</errorCode>" in nonsense.body)
        assertEquals(404, friend.ask("GET", "/AVTransport/../../etc/passwd").status)
    }

    @Test
    fun `whoever asks too often waits, and the others do not`() {
        TvAmongOtherApps(FRIEND, door = TvDoor(3.0, 0.001)).use { busy ->
            val eager = AnotherDevice(FRIEND, busy)
            repeat(3) { assertEquals(200, eager.ask("GET", "/description.xml").status) }

            assertTrue(runCatching { eager.ask("GET", "/description.xml") }.isFailure)
            assertEquals(200, AnotherDevice("127.0.0.3", busy).ask("GET", "/description.xml").status)
        }
    }

    @Test
    fun `it lists what this TV has a decoder for, and no photos`() {
        val sink = friend.call(UpnpDevice.CONNECTION_MANAGER, "GetProtocolInfo").getValue("Sink")
        val types = sink.split(',').map { it.split(':')[2] }

        assertTrue("$types", types.containsAll(listOf("video/mp4", "video/x-matroska", "audio/mpeg", "audio/mp3")))
        assertTrue(DlnaControl.takesPictures(sink))
        assertEquals("application/vnd.apple.mpegurl", DlnaControl.hlsMimeFrom(sink, picture = true))
        val not = listOf("video/webm", "audio/flac", "audio/ac3", "image/jpeg", "*")
        assertEquals(emptyList<String>(), not.filter { it in types })
    }

    @Test
    fun `the volume and the mute are the TV's own`() {
        assertEquals("30", friend.rendering("GetVolume")["CurrentVolume"])

        friend.rendering("SetVolume", "DesiredVolume" to "150")
        assertEquals(100, tv.player.state.volumePercent)
        friend.rendering("SetVolume", "DesiredVolume" to "40")
        friend.rendering("SetMute", "DesiredMute" to "1")
        assertEquals("1", friend.rendering("GetMute")["CurrentMute"])
        assertEquals(0, tv.player.state.volumePercent)

        friend.rendering("SetMute", "DesiredMute" to "0")
        assertEquals("0" to 40, friend.rendering("GetMute")["CurrentMute"] to tv.player.state.volumePercent)
    }

    @Test
    fun `turned up at the TV itself, it is muted no more, and can be muted again`() {
        friend.rendering("SetMute", "DesiredMute" to "1")
        assertEquals("1", friend.rendering("GetMute")["CurrentMute"])

        tv.player.volume(50)
        assertEquals("0", friend.rendering("GetMute")["CurrentMute"])
        friend.rendering("SetMute", "DesiredMute" to "0")
        assertEquals("the volume of before does not come back", 50, tv.player.state.volumePercent)

        friend.rendering("SetMute", "DesiredMute" to "1")
        assertEquals(0, tv.player.state.volumePercent)
        friend.rendering("SetMute", "DesiredMute" to "0")
        assertEquals(50, tv.player.state.volumePercent)
    }

    private companion object {
        const val FRIEND = "127.0.0.2"
        val REQUIRED = mapOf(
            UpnpDevice.AV_TRANSPORT to listOf(
                "SetAVTransportURI", "GetMediaInfo", "GetTransportInfo", "GetPositionInfo", "GetDeviceCapabilities",
                "GetTransportSettings", "Stop", "Play", "Pause", "Seek", "Next", "Previous",
            ),
            UpnpDevice.RENDERING_CONTROL to listOf("ListPresets", "SelectPreset", "GetVolume", "SetVolume", "GetMute"),
            UpnpDevice.CONNECTION_MANAGER to
                listOf("GetProtocolInfo", "GetCurrentConnectionIDs", "GetCurrentConnectionInfo"),
        )
    }
}
