package com.dewijones92.totum.playback.cast.discovery

import com.dewijones92.totum.playback.cast.tv.dlna.rendererIdOf
import org.junit.Assert.assertEquals
import org.junit.Test

class NearbyDeduplicatorTest {

    private fun device(
        id: String,
        name: String,
        host: String,
        protocol: DiscoveredProtocol,
        port: Int = 7000,
    ) = DiscoveredDevice(
        id = id,
        name = name,
        host = host,
        port = port,
        protocol = protocol,
    )

    @Test
    fun `configured home hosts and normalized home labels are excluded`() {
        val discovered = listOf(
            device("lg-ap", "LG OLED65C24LA", "192.168.0.219", DiscoveredProtocol.AIRPLAY),
            device("lr-cc", "Living Room TV!", "192.168.0.220", DiscoveredProtocol.CHROMECAST, 8009),
            device("hotel-tv", "Hotel Samsung", "192.168.1.50", DiscoveredProtocol.DLNA, 9197),
        )

        val result = NearbyDeduplicator.deduplicate(
            discovered = discovered,
            configuredHomeHosts = setOf("192.168.0.219"),
            configuredHomeLabels = setOf("living-room-tv"),
        )

        assertEquals(listOf("hotel-tv"), result.map { it.id })
    }

    @Test
    fun `multi-protocol discoveries on the same host merge preferring CHROMECAST over AIRPLAY over DLNA`() {
        val discovered = listOf(
            device("d1", "TV A", "10.0.0.10", DiscoveredProtocol.DLNA, 1285),
            device("a1", "TV A", "10.0.0.10", DiscoveredProtocol.AIRPLAY, 7000),
            device("c1", "TV A", "10.0.0.10", DiscoveredProtocol.CHROMECAST, 8009),
            device("d2", "TV B", "10.0.0.20", DiscoveredProtocol.DLNA, 1285),
            device("a2", "TV B", "10.0.0.20", DiscoveredProtocol.AIRPLAY, 7000),
            device("d3", "TV C", "10.0.0.30", DiscoveredProtocol.DLNA, 1285),
        )

        val result = NearbyDeduplicator.deduplicate(discovered, emptySet(), emptySet())

        assertEquals(
            listOf(
                "c1" to DiscoveredProtocol.CHROMECAST,
                "a2" to DiscoveredProtocol.AIRPLAY,
                "d3" to DiscoveredProtocol.DLNA,
            ),
            result.map { it.id to it.protocol },
        )
        assertEquals(
            listOf(DiscoveredProtocol.AIRPLAY, DiscoveredProtocol.DLNA),
            result[0].alternatives.map { it.protocol },
        )
        assertEquals(
            listOf(DiscoveredProtocol.CHROMECAST, DiscoveredProtocol.AIRPLAY, DiscoveredProtocol.DLNA),
            result[0].allOptions.map { it.protocol },
        )
        assertEquals(listOf(DiscoveredProtocol.DLNA), result[1].alternatives.map { it.protocol })
        assertEquals(emptyList<DiscoveredDevice>(), result[2].alternatives)
    }

    @Test
    fun `a Totum TV comes first in the list, before other TVs and before other apps on its own TV`() {
        val discovered = listOf(
            device("kodi", "Kodi", "10.0.0.10", DiscoveredProtocol.DLNA, 1285),
            device("castbay", "CastBay", "10.0.0.20", DiscoveredProtocol.DLNA, 49152),
            device("castbay-ap", "CastBay", "10.0.0.20", DiscoveredProtocol.AIRPLAY, 7000),
            device("own-cast", "A TV", "10.0.0.20", DiscoveredProtocol.CHROMECAST, 8009),
            device("totum", "A TV", "10.0.0.20", DiscoveredProtocol.TOTUM_TV, 8766),
        )

        val result = NearbyDeduplicator.deduplicate(discovered, emptySet(), emptySet())

        assertEquals(
            listOf(listOf("totum", "own-cast"), listOf("kodi"), listOf("castbay-ap", "castbay")),
            result.map { row -> row.allOptions.map { it.id } },
        )
    }

    @Test
    fun `a Totum TV is offered although the Pi knows the same TV under another way in`() {
        val discovered = listOf(
            device("totum", "Living Room TV", "10.0.0.20", DiscoveredProtocol.TOTUM_TV, 8766),
            device("dlna", "Living Room TV", "10.0.0.20", DiscoveredProtocol.DLNA, 1285),
        )

        val result = NearbyDeduplicator.deduplicate(discovered, setOf("10.0.0.20"), setOf("living room tv"))

        assertEquals(listOf("totum"), result.map { it.id })
        assertEquals(emptyList<DiscoveredDevice>(), result[0].alternatives)
    }

    @Test
    fun `two apps on one TV are both offered, each by its own name with its own ways`() {
        val discovered = listOf(
            device("bay-dlna", "CastBay (TV)", "10.0.0.10", DiscoveredProtocol.DLNA, 41499),
            device("kodi", "Kodi (TV)", "10.0.0.10", DiscoveredProtocol.DLNA, 1806),
            device("bay-air", "CastBay (TV)", "10.0.0.10", DiscoveredProtocol.AIRPLAY, 7000),
            device("own-cast", "Living Room", "10.0.0.10", DiscoveredProtocol.CHROMECAST, 8009),
        )

        val result = NearbyDeduplicator.deduplicate(discovered, emptySet(), emptySet())

        assertEquals(
            listOf(listOf("own-cast"), listOf("bay-air", "bay-dlna"), listOf("kodi")),
            result.map { row -> row.allOptions.map { it.id } },
        )
    }

    @Test
    fun `two apps that have the same name are two rows, and one device heard twice is one`() {
        val one = device("one", "TV", "10.0.0.10", DiscoveredProtocol.DLNA, 1000)
        val other = device("other", "[TV]", "10.0.0.10", DiscoveredProtocol.DLNA, 2000)

        val result = NearbyDeduplicator.deduplicate(listOf(one, other, one), emptySet(), emptySet())

        assertEquals(listOf("one", "other"), result.map { it.id })
    }

    @Test
    fun `a Totum TV that is also a DLNA renderer stands there once, whatever its names and addresses`() {
        val renderer = "dlna-uuid:${rendererIdOf("tv-1")}::urn:schemas-upnp-org:device:MediaRenderer:1"
        val discovered = listOf(
            device(renderer, "Another name", "10.0.0.21", DiscoveredProtocol.DLNA, 8767),
            device("totum-tv-1", "Living Room TV", "10.0.0.20", DiscoveredProtocol.TOTUM_TV, 8766)
                .copy(deviceId = "tv-1"),
            device("dlna-uuid:of-the-TV-itself", "Living Room TV", "10.0.0.20", DiscoveredProtocol.DLNA, 1285),
        )

        val result = NearbyDeduplicator.deduplicate(discovered, emptySet(), emptySet())

        assertEquals(listOf("totum-tv-1"), result.map { it.id })
        assertEquals(listOf("dlna-uuid:of-the-TV-itself"), result.single().alternatives.map { it.id })
    }
}
