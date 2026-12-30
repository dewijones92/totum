package com.dewijones92.totum.cast

import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PlaysFrom

/** One device this phone sends to itself. A Totum TV that the home server reaches too has both ways in this one row. */
data class NearbyRow(val device: DiscoveredDevice, val fromHome: PlayOnOption? = null, val lastWay: PlaysFrom? = null) {
    val isFound: Boolean get() = !device.remembered

    val hasBothWays: Boolean get() = fromHome != null && isFound

    /** What a tap on the row does. Null when both ways are open and none was taken before: then it is asked. */
    val onTap: PlaysFrom?
        get() = when {
            fromHome == null -> PlaysFrom.THIS_PHONE
            !isFound -> PlaysFrom.HOME
            else -> lastWay
        }
}

/** Every device once. What [fromHome] holds has no row of its own beside it. */
class DevicesOnce(val fromHome: List<PlayOnOption>, val nearby: List<NearbyRow>)

fun eachDeviceOnce(
    options: List<PlayOnOption>,
    devices: List<DiscoveredDevice>,
    lastWay: (tvId: String) -> PlaysFrom?,
): DevicesOnce {
    val rows = devices.map { device ->
        val tv = device.deviceId?.takeIf { device.protocol == DiscoveredProtocol.TOTUM_TV }
        val option = options.firstOrNull { !it.isPhone && it.id == tv }
        NearbyRow(device, option, option?.let { lastWay(it.id) })
    }
    val shown = rows.mapNotNull { it.fromHome?.id }.toSet()
    return DevicesOnce(options.filterNot { it.id in shown }, rows)
}
