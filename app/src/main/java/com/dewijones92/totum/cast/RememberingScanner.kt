package com.dewijones92.totum.cast

import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvs
import com.dewijones92.totum.playback.cast.tv.RememberedTv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class RememberingScanner(
    private val search: NearbyScanner,
    private val tvs: PairedTvs,
    scope: CoroutineScope,
) : NearbyScanner by search {
    override val devices: StateFlow<List<DiscoveredDevice>> = search.devices.map(::withTheOnesNotFound)
        .stateIn(scope, SharingStarted.WhileSubscribed(), emptyList())

    private fun withTheOnesNotFound(found: List<DiscoveredDevice>): List<DiscoveredDevice> {
        val here = found.flatMap { it.allOptions }.filter { it.protocol == DiscoveredProtocol.TOTUM_TV }
        here.forEach { tvs.remember(RememberedTv(it.deviceId.orEmpty(), it.name, it.host, it.port)) }
        val hereIds = here.map { it.deviceId }.toSet()
        val remembered = tvs.remembered().filter { it.id !in hereIds }.sortedBy { it.name.lowercase() }
        val others = found.filterNot { device -> remembered.any { device.isTheRendererOf(it.id) } }
        return others + remembered.map(::notFound)
    }

    private fun notFound(tv: RememberedTv) = DiscoveredDevice(
        id = "totum-tv-${tv.id}",
        name = tv.name,
        host = tv.host,
        port = tv.port,
        protocol = DiscoveredProtocol.TOTUM_TV,
        deviceId = tv.id,
        requiresPairing = true,
        remembered = true,
    )
}
