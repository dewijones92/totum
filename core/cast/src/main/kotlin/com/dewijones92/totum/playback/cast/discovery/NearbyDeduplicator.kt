package com.dewijones92.totum.playback.cast.discovery

import com.dewijones92.totum.common.LogOnChange

public object NearbyDeduplicator {

    private const val TAG = "cast-discovery"

    private val said = LogOnChange(TAG)

    private val PRIORITY: Map<DiscoveredProtocol, Int> = mapOf(
        DiscoveredProtocol.TOTUM_TV to 0,
        DiscoveredProtocol.CHROMECAST to 1,
        DiscoveredProtocol.AIRPLAY to 2,
        DiscoveredProtocol.DLNA to 3,
    )

    public fun deduplicate(
        discovered: List<DiscoveredDevice>,
        configuredHomeHosts: Set<String>,
        configuredHomeLabels: Set<String>,
        changes: LogOnChange = said,
    ): List<DiscoveredDevice> {
        val homeHosts = configuredHomeHosts.map { normalizeHost(it) }.filter { it.isNotEmpty() }.toSet()
        val ownLinks = discovered.filter { it.protocol == DiscoveredProtocol.TOTUM_TV }.mapNotNull { it.deviceId }
        val homeLabels = configuredHomeLabels.map { normalizeLabel(it) }.filter { it.isNotEmpty() }.toSet()

        val excluded = mutableListOf<String>()
        val kept = mutableListOf<DiscoveredDevice>()
        for (device in discovered) {
            val hostKey = normalizeHost(device.host)
            val labelKey = normalizeLabel(device.name)
            val described = "\"${device.name}\" (${device.protocol} ${device.host})"
            when {
                device.protocol == DiscoveredProtocol.TOTUM_TV -> kept += device
                ownLinks.any(device::isTheRendererOf) ->
                    excluded += "$described: the same Totum TV is there by its own link"
                hostKey.isNotEmpty() && hostKey in homeHosts ->
                    excluded += "$described: host already configured as home Pi target"
                labelKey.isNotEmpty() && labelKey in homeLabels ->
                    excluded += "$described: label already configured as home Pi target"
                else -> kept += device
            }
        }

        val byHost = linkedMapOf<String, MutableList<DiscoveredDevice>>()
        for (device in kept) {
            val key = normalizeHost(device.host).ifEmpty { device.id }
            byHost.getOrPut(key) { mutableListOf() } += device
        }

        val grouped = mutableListOf<String>()
        val result = byHost.values.flatMap(::byName).map { ordered ->
            val primary = ordered.first()
            val others = ordered.drop(1)
            if (others.isNotEmpty()) {
                grouped += "${ordered.size} protocols on ${primary.host} (\"${primary.name}\"): " +
                    "primary=${primary.protocol.name}, alternatives=[${others.joinToString { it.protocol.name }}]"
            }
            primary.copy(alternatives = others)
        }.sortedByDescending { it.protocol == DiscoveredProtocol.TOTUM_TV }
        changes.log("merge", merged(discovered.size, result.size, excluded, grouped))
        return result
    }

    private fun byName(onOneHost: List<DiscoveredDevice>): List<List<DiscoveredDevice>> {
        val rows = mutableListOf<MutableList<DiscoveredDevice>>()
        val ordered = onOneHost.distinctBy { it.id }.sortedBy { PRIORITY[it.protocol] ?: Int.MAX_VALUE }
        for (device in ordered.map { it.copy(alternatives = emptyList()) }) {
            val name = normalizeLabel(device.name)
            val row = rows.firstOrNull { row ->
                normalizeLabel(row.first().name) == name && row.none { it.protocol == device.protocol }
            }
            if (row != null) row += device else rows += mutableListOf(device)
        }
        return rows
    }

    private fun merged(found: Int, shown: Int, excluded: List<String>, grouped: List<String>): String =
        "dewidebug dedup merged $found discovered into $shown; " +
            "excluded ${excluded.size}${listed(excluded)}; grouped ${grouped.size}${listed(grouped)}"

    private fun listed(lines: List<String>): String =
        if (lines.isEmpty()) "" else lines.sorted().joinToString(prefix = " [", separator = "; ", postfix = "]")

    private fun normalizeHost(host: String): String = host.trim().lowercase()

    private fun normalizeLabel(label: String): String =
        label.trim().lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()
}
