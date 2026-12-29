package com.dewijones92.totum.cast

import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvsInMemory
import com.dewijones92.totum.playback.cast.tv.RememberedTv
import com.dewijones92.totum.playback.cast.tv.dlna.rendererIdOf
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RememberingScannerTest {
    private val tvs = PairedTvsInMemory("a-phone", "A phone").apply { keep("bedroom", "a secret") }
    private val search = EmptyNearbyScanner()

    private fun tv(id: String, host: String = "10.0.0.20") =
        DiscoveredDevice("totum-tv-$id", "The $id", host, 8766, DiscoveredProtocol.TOTUM_TV, deviceId = id)

    private val speaker = DiscoveredDevice("speaker", "A speaker", "10.0.0.30", 7000, DiscoveredProtocol.AIRPLAY)

    private fun shown(vararg found: List<DiscoveredDevice>): List<DiscoveredDevice> {
        var last = emptyList<DiscoveredDevice>()
        runTest(UnconfinedTestDispatcher()) {
            val scanner = RememberingScanner(search, tvs, backgroundScope)
            backgroundScope.launch { scanner.devices.collect { last = it } }
            found.forEach { search.mutableDevices.value = it }
        }
        return last
    }

    @Test
    fun `a paired TV that is not found any more stays in the list, last, at its last address`() {
        val left = shown(listOf(tv("bedroom", "10.0.0.21")), listOf(speaker))

        assertEquals(listOf("speaker", "totum-tv-bedroom"), left.map { it.id })
        assertEquals(listOf(false, true), left.map { it.remembered })
        assertEquals("10.0.0.21", left.last().host)
    }

    @Test
    fun `a TV that is found stands there once`() {
        tvs.remember(RememberedTv("bedroom", "The bedroom", "10.0.0.9", 8766))

        assertEquals(listOf(tv("bedroom")), shown(listOf(tv("bedroom"))))
        assertEquals("10.0.0.20", tvs.remembered().single().host)
    }

    @Test
    fun `a paired TV that is found only over DLNA stands there once, by its own link`() {
        tvs.remember(RememberedTv("bedroom", "The bedroom", "10.0.0.20", 8766))
        val renderer = DiscoveredDevice(
            id = "dlna-uuid:${rendererIdOf("bedroom")}::urn:schemas-upnp-org:device:MediaRenderer:1",
            name = "The bedroom",
            host = "10.0.0.20",
            port = 8767,
            protocol = DiscoveredProtocol.DLNA,
        )
        val another = renderer.copy(id = "dlna-uuid:${rendererIdOf("kitchen")}::upnp:rootdevice")

        assertEquals(listOf(another.id, "totum-tv-bedroom"), shown(listOf(renderer, another)).map { it.id })
    }

    @Test
    fun `a TV this phone never paired with, or has forgotten, is not kept`() {
        assertEquals(emptyList<DiscoveredDevice>(), shown(listOf(tv("kitchen")), emptyList()))

        shown(listOf(tv("bedroom")))
        tvs.forget("bedroom")

        assertEquals(emptyList<DiscoveredDevice>(), shown(emptyList()))
    }
}
