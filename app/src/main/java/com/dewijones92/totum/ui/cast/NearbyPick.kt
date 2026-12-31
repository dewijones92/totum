package com.dewijones92.totum.ui.cast

import com.dewijones92.totum.cast.DevicesOnce
import com.dewijones92.totum.cast.NearbyDeviceController
import com.dewijones92.totum.cast.NearbyRow
import com.dewijones92.totum.cast.eachDeviceOnce
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.tv.PlaysFrom

/** What a list of nearby devices does. [chosenAtHome] is the device of the home server that plays go to now. */
internal class NearbyPick(
    private val nearby: NearbyDeviceController?,
    val chosenAtHome: String? = null,
    private val onHome: (PlayOnOption) -> Unit,
    private val onPhone: (DiscoveredDevice) -> Unit,
    private val onLetIn: () -> Unit = {},
) {
    fun isPaired(device: DiscoveredDevice): Boolean = nearby?.isPaired(device) == true

    fun canLetIn(row: NearbyRow): Boolean = row.fromHome == null && nearby?.fromHome?.canLetIn(row.device) == true

    fun letIn(row: NearbyRow) {
        onLetIn()
        nearby?.fromHome?.ask(row.device, "the button in its row")
    }

    fun take(row: NearbyRow, way: PlaysFrom) {
        val home = row.fromHome
        if (home != null) nearby?.tvNotes?.went(home.id, way)
        if (home != null && way == PlaysFrom.HOME) onHome(home) else onPhone(row.device)
    }
}

internal fun eachDeviceOnce(
    nearby: NearbyDeviceController?,
    options: List<PlayOnOption>,
    devices: List<DiscoveredDevice>,
): DevicesOnce = nearby?.let { eachDeviceOnce(options, devices, it.tvNotes::lastWay) }
    ?: DevicesOnce(options, nearby = emptyList())
