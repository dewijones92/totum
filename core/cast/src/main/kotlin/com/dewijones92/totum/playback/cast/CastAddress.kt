package com.dewijones92.totum.playback.cast

public data class CastNetwork(
    val wifi: Boolean,
    val ethernet: Boolean,
    val vpn: Boolean,
    val ipv4: List<String>,
    val routes: List<String> = emptyList(),
) {
    val label: String
        get() {
            val kinds = listOfNotNull("wifi".takeIf { wifi }, "ethernet".takeIf { ethernet }, "vpn".takeIf { vpn })
                .ifEmpty { listOf("other") }.joinToString("+")
            val addresses = ipv4.ifEmpty { listOf("no-ipv4") }.joinToString(",")
            val routing = if (vpn && routes.isNotEmpty()) " routes=${routes.joinToString(",")}" else ""
            return "$kinds $addresses$routing"
        }
}

public data class CastRelay(val baseUrl: String, val viaTunnelAddress: String)

public data class RelayChoice(val relay: CastRelay?, val reason: String)

public object CastAddress {

    public fun relayFor(address: String, networks: List<CastNetwork>, homeServer: String?): CastRelay? =
        chooseRelay(address, networks, homeServer).relay

    public fun chooseRelay(address: String, networks: List<CastNetwork>, homeServer: String?): RelayChoice {
        val host = homeServer?.takeIf { it.isNotBlank() }
            ?: return RelayChoice(null, "no home server is signed in, so there is no relay to use")
        val routes = networks.filter { it.vpn }.flatMap { it.routes }
        if (!vpnCarries(address, networks)) {
            return RelayChoice(
                null,
                "no VPN route covers $address (VPN routes seen: ${routes.ifEmpty { listOf("none") }})"
            )
        }
        val tunnels = networks.filter { it.vpn }.flatMap { it.ipv4 }
        val tunnel = tunnels.firstOrNull { it == HOME_VPN_PHONE }
            ?: return RelayChoice(
                null,
                "a VPN route covers $address but this phone's tunnel address is not $HOME_VPN_PHONE " +
                    "(tunnel addresses seen: ${tunnels.ifEmpty { listOf("none") }}), so the home relay cannot reach it",
            )
        return RelayChoice(
            CastRelay("https://$host$RELAY_PATH", tunnel),
            "the VPN routes $routes cover $address, which the tunnel would answer from the wrong source, " +
                "and the tunnel address is $tunnel",
        )
    }

    public fun isRelay(base: String): Boolean = base.startsWith("https://") && base.endsWith(RELAY_PATH)

    internal const val HOME_VPN_PHONE = "10.13.13.2"
    private const val RELAY_PATH = "/cast"

    public fun vpnCarries(address: String, networks: List<CastNetwork>): Boolean =
        networks.any { network -> network.vpn && network.routes.any { covers(it, address) } }

    public fun covers(prefix: String, address: String): Boolean {
        val (net, bits) = prefix.split('/').takeIf { it.size == 2 } ?: return false
        val length = bits.toIntOrNull()?.takeIf { it in 0..IPV4_BITS } ?: return false
        val network = ipv4(net) ?: return false
        val host = ipv4(address) ?: return false
        if (length == 0) return true
        val mask = (-1L shl (IPV4_BITS - length)) and FULL_MASK
        return network and mask == host and mask
    }

    private fun ipv4(text: String): Long? {
        val parts = text.split('.').map { it.toIntOrNull() ?: return null }
        if (parts.size != IPV4_PARTS || parts.any { it !in 0..OCTET_MAX }) return null
        return parts.fold(0L) { acc, part -> (acc shl OCTET_BITS) or part.toLong() }
    }

    private const val IPV4_BITS = 32
    private const val IPV4_PARTS = 4
    private const val OCTET_BITS = 8
    private const val OCTET_MAX = 255
    private const val FULL_MASK = 0xFFFFFFFFL

    public fun choose(networks: List<CastNetwork>): String? {
        val local = networks.filter { !it.vpn && it.ipv4.isNotEmpty() }
        return (local.firstOrNull { it.wifi } ?: local.firstOrNull { it.ethernet })?.ipv4?.first()
    }
}
