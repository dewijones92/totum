package com.dewijones92.totum.playback.cast.discovery

import com.dewijones92.totum.common.Diag

public object NearbyDeduplicator {

    private const val TAG = "cast-discovery"

    private val PRIORITY: Map<DiscoveredProtocol, Int> = mapOf(
        DiscoveredProtocol.CHROMECAST to 0,
        DiscoveredProtocol.AIRPLAY to 1,
        DiscoveredProtocol.DLNA to 2,
    )

    public fun deduplicate(
        discovered: List<DiscoveredDevice>,
        configuredHomeHosts: Set<String>,
        configuredHomeLabels: Set<String>,
    ): List<DiscoveredDevice> {
        val homeHosts = configuredHomeHosts.map { normalizeHost(it) }.filter { it.isNotEmpty() }.toSet()
        val homeLabels = configuredHomeLabels.map { normalizeLabel(it) }.filter { it.isNotEmpty() }.toSet()

        val kept = mutableListOf<DiscoveredDevice>()
        for (device in discovered) {
            val hostKey = normalizeHost(device.host)
            val labelKey = normalizeLabel(device.name)
            when {
                hostKey.isNotEmpty() && hostKey in homeHosts -> {
                    Diag.log(
                        TAG,
                        "dewidebug dedup excluded \"${device.name}\" (${device.protocol} ${device.host}): " +
                            "host already configured as home Pi target",
                    )
                }
                labelKey.isNotEmpty() && labelKey in homeLabels -> {
                    Diag.log(
                        TAG,
                        "dewidebug dedup excluded \"${device.name}\" (${device.protocol} ${device.host}): " +
                            "label already configured as home Pi target",
                    )
                }
                else -> kept += device
            }
        }

        val byHost = linkedMapOf<String, MutableList<DiscoveredDevice>>()
        for (device in kept) {
            val key = normalizeHost(device.host).ifEmpty { device.id }
            byHost.getOrPut(key) { mutableListOf() } += device
        }

        return byHost.values.map { group ->
            val ordered = group
                .sortedBy { PRIORITY[it.protocol] ?: Int.MAX_VALUE }
                .distinctBy { it.protocol }
                .map { it.copy(alternatives = emptyList()) }
            val primary = ordered.first()
            val others = ordered.drop(1)
            if (others.isNotEmpty()) {
                val alts = others.joinToString { it.protocol.name }
                Diag.log(
                    TAG,
                    "dewidebug dedup grouped ${ordered.size} protocols on ${primary.host} " +
                        "(\"${primary.name}\"): primary=${primary.protocol.name}, alternatives=[$alts]",
                )
            }
            primary.copy(alternatives = others)
        }
    }

    private fun normalizeHost(host: String): String = host.trim().lowercase()

    private fun normalizeLabel(label: String): String =
        label.trim().lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
}
