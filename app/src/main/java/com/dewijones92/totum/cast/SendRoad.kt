package com.dewijones92.totum.cast

import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/** How one device is reached. What a send does before and after is the same for all of them ([DeviceSends]). */
internal interface SendRoad {
    val id: String
    val device: String

    /** What was loaded moves over by itself first, and the chosen item follows it. */
    val loadedMovesFirst: Boolean

    fun isThere(): Boolean

    /** Asks for the connection and waits for its end. [itemWaits] says whether something is chosen for the device. */
    suspend fun connect(itemWaits: () -> Boolean): CastStartEnd

    fun letGo(why: String)
}

internal class SendRoads(
    private val scanner: NearbyScanner,
    private val playback: PlaybackController,
    private val ports: DeviceSendPorts,
) {
    fun to(device: DiscoveredDevice, credentials: HapCredentials?): SendRoad = when (device.protocol) {
        DiscoveredProtocol.CHROMECAST -> ChromecastRoad(device.name, device.routeId, ports.starts, scanner)
        DiscoveredProtocol.DLNA, DiscoveredProtocol.AIRPLAY -> NearbyRoad(device, credentials, playback, ports)
    }

    /** For a start that was not begun here, but with the Cast button or by the system. */
    fun again(problem: CastStartEnd.Problem): SendRoad =
        ChromecastRoad(problem.device, problem.routeId, ports.starts, scanner)
}

private class ChromecastRoad(
    override val device: String,
    private val routeId: String?,
    private val starts: CastStarts,
    private val scanner: NearbyScanner,
) : SendRoad {
    override val id: String = "chromecast $device $routeId"
    override val loadedMovesFirst: Boolean = true

    override fun isThere(): Boolean = starts.isOn(device)

    override suspend fun connect(itemWaits: () -> Boolean): CastStartEnd =
        starts.connect(device, CastStarts.WAIT_MS) { routeId != null && scanner.selectChromecastRoute(routeId) }

    override fun letGo(why: String) {
        starts.letGo(device, why)
        routeId?.let(scanner::letGoOfChromecastRoute)
    }
}

/** DLNA and AirPlay: the playback service connects, and tells how it ended. */
private class NearbyRoad(
    private val to: DiscoveredDevice,
    private val credentials: HapCredentials?,
    private val playback: PlaybackController,
    private val ports: DeviceSendPorts,
) : SendRoad {
    private enum class Heard { CONNECTED, MISSED, NEWER }

    override val id: String = to.id
    override val device: String = to.name
    override val loadedMovesFirst: Boolean = false

    /** Never: a device that is connected already is connected to afresh. */
    override fun isThere(): Boolean = false

    override suspend fun connect(itemWaits: () -> Boolean): CastStartEnd {
        val connection = playback.nearbyConnection.value
        val miss = playback.nearbyMiss.value
        val plays = ports.playsAskedFor.value
        val picks = ports.homeDevicePicks.value
        val castTo = playback.castDevice.value
        playback.connectNearby(to, credentials, requestItemIfIdle = !itemWaits())
        val heard = merge(
            playback.nearbyConnection.filter { it != connection && it?.deviceId == to.id }.map { Heard.CONNECTED },
            playback.nearbyMiss.filter { it != miss && it?.deviceId == to.id }.map { Heard.MISSED },
            // Without an item of its own the device gets whatever plays by then.
            ports.playsAskedFor.filter { it != plays && itemWaits() }.map { Heard.NEWER },
            ports.homeDevicePicks.filter { it != picks }.map { Heard.NEWER },
            playback.castDevice.filter { it != null && it != castTo && it != device }.map { Heard.NEWER },
        ).first()
        return when (heard) {
            Heard.CONNECTED -> CastStartEnd.Connected(device)
            Heard.MISSED -> CastStartEnd.Problem(device, null, CastTrouble.FAILED, inARow = 1, atMs = 0)
            Heard.NEWER -> CastStartEnd.LeftForAnother(device, "something newer")
        }
    }

    /** [DeviceSends] tells the service to give up what it still connects to, whichever device that is. */
    override fun letGo(why: String) = Unit
}
