package com.dewijones92.totum.playback.cast.discovery

import org.junit.Assert.assertEquals
import org.junit.Test

class KeptThroughMissesTest {

    private val list = KeptThroughMisses()
    private val tv = renderer("tv", "MediaRenderer")
    private val speaker = renderer("speaker", "MediaRenderer")

    private fun renderer(name: String, answeredAs: String, port: Int = 8_200) = DiscoveredDevice(
        id = "dlna-uuid:$name::urn:schemas-upnp-org:device:$answeredAs:1",
        name = name,
        host = "192.0.2.7",
        port = port,
        protocol = DiscoveredProtocol.DLNA,
    )

    private fun search(vararg answered: DiscoveredDevice, on: String = "home") = list.after(answered.toList(), on)

    @Test
    fun `a device stays through two missed searches and goes at the third in a row`() {
        assertEquals(listOf(tv, speaker), search(tv, speaker))

        assertEquals("one miss, in its old place", listOf(tv, speaker), search(speaker))
        assertEquals("two misses", listOf(tv, speaker), search(speaker))
        assertEquals("the third", listOf(speaker), search(speaker))
        assertEquals("it comes back with its next answer", listOf(speaker, tv), search(tv, speaker))
    }

    @Test
    fun `any answer in between sets the count back to nothing`() {
        search(tv)
        repeat(2) { search() }
        search(tv)

        assertEquals(listOf(tv), search())
        assertEquals(listOf(tv), search())
        assertEquals(emptyList<DiscoveredDevice>(), search())
    }

    @Test
    fun `a search that could not be made is no missed one`() {
        search(tv)

        repeat(5) { assertEquals(listOf(tv), list.after(found = null, searchedOn = "home")) }

        assertEquals(listOf(tv), search())
        assertEquals(listOf(tv), search())
        assertEquals(emptyList<DiscoveredDevice>(), search())
    }

    @Test
    fun `on another network the old devices go at once, whether a search could be made there or not`() {
        search(tv)
        assertEquals(listOf(speaker), search(speaker, on = "somewhere else"))

        assertEquals(emptyList<DiscoveredDevice>(), list.after(found = null, searchedOn = null))
        assertEquals("and they are not remembered", emptyList<DiscoveredDevice>(), search(on = "somewhere else"))
    }

    @Test
    fun `a device that answers in another way or at another port is the same one, as it is now`() {
        search(tv)
        val now = renderer("tv", "AVTransport", port = 8_300)

        assertEquals(listOf(now), search(now))
    }
}
