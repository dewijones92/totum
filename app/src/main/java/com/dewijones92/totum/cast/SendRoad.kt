package com.dewijones92.totum.cast

import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge

/** How one device is reached. What a send does before and after is the same for all of them ([DeviceSends]). */
internal interface SendRoad {
    val id: String
    val device: String

    /** What was loaded moves over by itself first, and the chosen item follows it. */
    val loadedMovesFirst: Boolean

    fun isThere(): Boolean

    /**
     * Asks for the connection and waits for its end. [itemWaits] says whether something is chosen for the device, and
     * [insteadOf] which devices were given up for it: one of those that connects after all is no newer choice.
     */
    suspend fun connect(insteadOf: Set<String>, itemWaits: () -> Boolean): CastStartEnd

    fun letGo(why: String)
}

internal class SendRoads(
    private val scanner: NearbyScanner,
    private val playback: PlaybackController,
    private val ports: DeviceSendPorts,
    private val pins: PinPairing,
) {
    fun to(device: DiscoveredDevice): SendRoad = when (device.protocol) {
        DiscoveredProtocol.CHROMECAST -> ChromecastRoad(device.name, device.routeId, ports.starts, scanner)
        DiscoveredProtocol.DLNA, DiscoveredProtocol.AIRPLAY, DiscoveredProtocol.TOTUM_TV ->
            NearbyRoad(device, pins, playback, ports)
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

    override suspend fun connect(insteadOf: Set<String>, itemWaits: () -> Boolean): CastStartEnd =
        starts.connect(device, CastStarts.WAIT_MS) { routeId != null && scanner.selectChromecastRoute(routeId) }

    override fun letGo(why: String) {
        starts.letGo(device, why)
        routeId?.let(scanner::letGoOfChromecastRoute)
    }
}

/** Totum TV, DLNA and AirPlay: the playback service connects, and tells how it ended. */
private class NearbyRoad(
    private val to: DiscoveredDevice,
    private val pins: PinPairing,
    private val playback: PlaybackController,
    private val ports: DeviceSendPorts,
) : SendRoad {
    override val id: String = to.id
    override val device: String = to.name
    override val loadedMovesFirst: Boolean = false

    /** Never: a device that is connected already is connected to afresh. */
    override fun isThere(): Boolean = false

    override suspend fun connect(
        insteadOf: Set<String>,
        itemWaits: () -> Boolean,
    ): CastStartEnd = ports.starts.reach(device) {
        merge(newerChoice(insteadOf, itemWaits), answer(itemWaits)).first()
    }

    private fun newerChoice(insteadOf: Set<String>, itemWaits: () -> Boolean): Flow<Heard> {
        val plays = ports.playsAskedFor.value
        val picks = ports.homeDevicePicks.value
        val castTo = playback.castDevice.value
        return merge(
            // Without an item of its own the device gets whatever plays by then.
            ports.playsAskedFor.filter { it != plays && itemWaits() },
            ports.homeDevicePicks.filter { it != picks },
            playback.castDevice.filter { it != null && it != castTo && it != device && it !in insteadOf },
        ).map { Heard.Newer }
    }

    private fun answer(itemWaits: () -> Boolean): Flow<Heard> = flow {
        val credentials = pins.paired(to)
        val connection = playback.nearbyConnection.value
        val miss = playback.nearbyMiss.value
        playback.connectNearby(to, credentials, requestItemIfIdle = !itemWaits())
        emitAll(
            merge(
                playback.nearbyConnection.filter { it != connection && it?.deviceId == to.id }.map { Heard.Connected },
                playback.nearbyMiss.filter { it != miss && it?.deviceId == to.id }
                    .map { Heard.Missed(playback.nearbyProblem.value) },
            ),
        )
    }

    /** [DeviceSends] tells the service to give up what it still connects to, whichever device that is. */
    override fun letGo(why: String) = pins.letGo(to)
}
