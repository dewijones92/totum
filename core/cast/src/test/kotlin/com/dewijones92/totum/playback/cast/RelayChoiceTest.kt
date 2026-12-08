package com.dewijones92.totum.playback.cast

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RelayChoiceTest {

    private val wifi = CastNetwork(wifi = true, ethernet = false, vpn = false, ipv4 = listOf("192.168.0.85"))

    private fun vpn(address: String, vararg routes: String) =
        CastNetwork(wifi = false, ethernet = false, vpn = true, ipv4 = listOf(address), routes = routes.toList())

    private fun choose(networks: List<CastNetwork>, homeServer: String? = "totum.example") =
        CastAddress.chooseRelay("192.168.0.85", networks, homeServer)

    @Test
    fun `at home with the tunnel carrying the Wi-Fi's network the relay is chosen, and the reason names the routes`() {
        val choice = choose(listOf(wifi, vpn("10.13.13.2", "0.0.0.0/0", "10.13.13.2/32")))

        assertNotNull(choice.relay)
        assertTrue(choice.reason, "0.0.0.0/0" in choice.reason && "192.168.0.85" in choice.reason)
    }

    @Test
    fun `at home with a tunnel that leaves the LAN alone the phone's own address is chosen, with the reason`() {
        val choice = choose(listOf(wifi, vpn("10.13.13.2", "10.13.13.0/24")))

        assertNull(choice.relay)
        assertTrue(choice.reason, "no VPN route covers 192.168.0.85" in choice.reason)
    }

    @Test
    fun `no tunnel at all is the phone's own address too`() {
        val choice = choose(listOf(wifi))

        assertNull(choice.relay)
        assertTrue(choice.reason, "no VPN route covers 192.168.0.85" in choice.reason)
    }

    @Test
    fun `a VPN that is not the home tunnel names the tunnel addresses it saw`() {
        val choice = choose(listOf(wifi, vpn("10.8.0.5", "0.0.0.0/0")))

        assertNull(choice.relay)
        assertTrue(choice.reason, "10.8.0.5" in choice.reason && CastAddress.HOME_VPN_PHONE in choice.reason)
    }

    @Test
    fun `no home server signed in is its own reason`() {
        val choice = choose(listOf(wifi, vpn("10.13.13.2", "0.0.0.0/0")), homeServer = " ")

        assertNull(choice.relay)
        assertTrue(choice.reason, "no home server" in choice.reason)
    }

    @Test
    fun `relayFor is the choice's relay, nothing more`() {
        val networks = listOf(wifi, vpn("10.13.13.2", "0.0.0.0/0"))

        assertEquals(choose(networks).relay, CastAddress.relayFor("192.168.0.85", networks, "totum.example"))
    }
}
