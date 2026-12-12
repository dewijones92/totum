package com.dewijones92.totum.playback.cast.discovery

import com.dewijones92.totum.common.Breadcrumbs
import com.dewijones92.totum.common.LogOnChange
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class NearbyDeduplicatorLoggingTest {

    private var changes = LogOnChange("cast-discovery")

    @Before
    fun setUp() {
        Breadcrumbs.clear()
        changes = LogOnChange("cast-discovery")
    }

    @After
    fun tearDown() {
        Breadcrumbs.clear()
    }

    private fun device(id: String, name: String, host: String, protocol: DiscoveredProtocol) =
        DiscoveredDevice(id = id, name = name, host = host, port = 7000, protocol = protocol)

    private fun said() = Breadcrumbs.snapshot().filter { it.tag == "cast-discovery" }.map { it.message }

    private val lg = device("lg-ap", "LG TV", "10.0.0.5", DiscoveredProtocol.AIRPLAY)
    private val hotel = device("hotel", "Hotel TV", "10.0.9.9", DiscoveredProtocol.DLNA)
    private val tvCast = device("tv-cc", "Den TV", "10.0.0.7", DiscoveredProtocol.CHROMECAST)
    private val tvAir = device("tv-ap", "Den TV", "10.0.0.7", DiscoveredProtocol.AIRPLAY)

    private fun merge(vararg found: DiscoveredDevice, homeHosts: Set<String> = setOf("10.0.0.5")) =
        NearbyDeduplicator.deduplicate(found.toList(), homeHosts, emptySet(), changes)

    @Test
    fun `the same exclusion found on every merge is said once`() {
        repeat(20) { merge(lg, hotel) }

        assertEquals(said().toString(), 1, said().size)
        assertTrue(said().toString(), "LG TV" in said().single() && "host already configured" in said().single())
    }

    @Test
    fun `an exclusion that begins, and one that ends, are each said`() {
        merge(hotel)
        merge(hotel, lg)
        merge(hotel, lg)
        merge(hotel)

        val lines = said()
        assertEquals(lines.toString(), 3, lines.size)
        assertTrue(lines.toString(), "LG TV" !in lines[0])
        assertTrue(lines.toString(), "LG TV" in lines[1])
        assertTrue(lines.toString(), "LG TV" !in lines[2])
    }

    @Test
    fun `the same grouping of protocols on one host is said once`() {
        repeat(10) { merge(tvCast, tvAir, hotel, homeHosts = emptySet()) }

        assertEquals(said().toString(), 1, said().size)
        assertTrue(said().toString(), "CHROMECAST" in said().single() && "AIRPLAY" in said().single())
    }

    @Test
    fun `a merge that changes nothing about what is excluded or grouped says nothing new`() {
        merge(hotel, tvCast)
        val first = said().size
        merge(tvCast, hotel)

        assertEquals(first, said().size)
    }

    @Test
    fun `the result of a merge is the same whether or not it was logged`() {
        val first = merge(lg, hotel, tvCast, tvAir)
        val second = merge(lg, hotel, tvCast, tvAir)

        assertEquals(first, second)
        assertEquals(listOf("hotel", "tv-cc"), first.map { it.id })
    }
}
