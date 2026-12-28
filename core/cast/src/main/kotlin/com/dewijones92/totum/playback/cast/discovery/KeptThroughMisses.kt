package com.dewijones92.totum.playback.cast.discovery

import com.dewijones92.totum.common.Diag

/**
 * A device that does not answer one search is still there more often than not: it was busy, or the question was lost.
 * So it stays through [MISSES_FORGIVEN] missed searches and goes at the next one in a row. It has no clock: it counts
 * the searches that ran.
 */
public class KeptThroughMisses {

    private class Kept(val device: DiscoveredDevice, val missed: Int)

    private var kept = emptyMap<String, Kept>()
    private var network: Any? = null

    /**
     * The devices to show after a search on [searchedOn] that [found] these, or null when no search could be made. On
     * another network the devices of the old one cannot be reached, so they go at once.
     */
    public fun after(found: List<DiscoveredDevice>?, searchedOn: Any?): List<DiscoveredDevice> {
        if (searchedOn != network) {
            if (kept.isNotEmpty()) Diag.log(TAG, "dewidebug SSDP: another network, so ${names()} left the list")
            kept = emptyMap()
            network = searchedOn
        }
        if (found != null) count(found.associateBy(::keyOf))
        return kept.values.map { it.device }
    }

    /** Each keeps its place in the list, so that no row moves under a finger. */
    private fun count(answered: Map<String, DiscoveredDevice>) {
        val known = kept.mapValues { (key, before) ->
            answered[key]?.let { Kept(it, missed = 0) } ?: Kept(before.device, before.missed + 1)
        }
        val new = answered.filterKeys { it !in kept }.mapValues { (_, device) -> Kept(device, missed = 0) }
        known.values.filter { it.missed > 0 }.forEach(::tell)
        kept = known.filterValues { it.missed <= MISSES_FORGIVEN } + new
    }

    private fun tell(silent: Kept) {
        Diag.log(
            TAG,
            "dewidebug SSDP: \"${silent.device.name}\" missed ${silent.missed} search(es) in a row, " +
                if (silent.missed <= MISSES_FORGIVEN) "kept in the list" else "so it left the list",
        )
    }

    private fun names(): String = kept.values.joinToString { "\"${it.device.name}\"" }

    private companion object {
        const val TAG = "cast-discovery"
        const val MISSES_FORGIVEN = 2

        /** One device answers as a renderer or as its service, whichever comes first, and the id holds which it was. */
        fun keyOf(device: DiscoveredDevice): String = "${device.id.substringBefore("::urn:")} ${device.host}"
    }
}
