package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.tv.PairedTvs
import com.dewijones92.totum.playback.cast.tv.StayChoice
import com.dewijones92.totum.playback.cast.tv.TvNotes
import com.dewijones92.totum.targets.PhoneRun
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class NearbyProtocolChoice(
    val device: DiscoveredDevice,
    val options: List<DiscoveredDevice>,
    val pendingItem: PlayableItem?,
)

/**
 * Coordinates tapping any discovered nearby LAN device across Totum TV, Chromecast, DLNA, and AirPlay,
 * including in-app PIN pairing for a Totum TV or an AirPlay receiver this phone does not know yet.
 */
@Suppress("LongParameterList")
class NearbyDeviceController(
    scanner: NearbyScanner,
    credentials: AirPlayCredentialStore,
    private val playbackController: PlaybackController,
    selectPhoneTarget: () -> Unit,
    private val playOnPhone: suspend (PlayableItem) -> Unit,
    ports: DeviceSendPorts,
    scope: CoroutineScope,
    ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val tvs: PairedTvs,
    /** Null where no home server can be asked. */
    val fromHome: TvFromHome? = null,
    private val playRunOnPhone: suspend (PhoneRun) -> Unit = { playOnPhone(it.start) },
    pairingFactory: (DiscoveredDevice) -> NearbyPairing = { nearbyPairing(it, tvs) },
) {
    private val pins = PinPairing(credentials, tvs, scope, ioDispatcher, pairingFactory, onNewTv = {
        fromHome?.ask(it, "it was just paired")
    })

    val sends: DeviceSends = DeviceSends(
        SendRoads(scanner, playbackController, ports, pins),
        ports,
        playbackController,
        selectPhoneTarget,
        ::playChosen,
        scope,
    )

    val itemOnItsWay: Boolean get() = sends.itemOnItsWay
    val devices: StateFlow<List<DiscoveredDevice>> = scanner.devices
    val vpnBlockingLan: StateFlow<Boolean> = scanner.vpnBlockingLan
    val vpnActive: StateFlow<Boolean> = scanner.vpnActive
    val connectedDeviceName: StateFlow<String?> = playbackController.nearbyDeviceName
    val problem: StateFlow<String?> = playbackController.nearbyProblem

    val pairingState: StateFlow<NearbyPairingUiState?> = pins.state

    val tvNotes: TvNotes get() = tvs.notes

    private val _protocolChoiceState = MutableStateFlow<NearbyProtocolChoice?>(null)
    val protocolChoiceState: StateFlow<NearbyProtocolChoice?> = _protocolChoiceState.asStateFlow()

    fun isPaired(device: DiscoveredDevice): Boolean = pins.isPaired(device)

    /** All that was chosen with an item on its way: played when that very item arrives, also after Try again. */
    @Volatile private var runOnItsWay: PhoneRun? = null

    /** [run] is all that was chosen with [item], where that is more than the item alone. */
    fun connect(device: DiscoveredDevice, item: PlayableItem? = null, run: PhoneRun? = null) {
        run?.let { runOnItsWay = it }
        selectOrConnect(device, pendingItem = item)
    }

    private suspend fun playChosen(item: PlayableItem) {
        val run = runOnItsWay?.takeIf { it.start === item } ?: return playOnPhone(item)
        runOnItsWay = null
        playRunOnPhone(run)
    }

    fun playItemOnNearby(item: MediaItem, device: DiscoveredDevice) {
        val playable = item.toPlayableOrNull()
        if (playable == null) {
            Diag.warn(TAG, "dewidebug nearby playItemOnNearby skipped: \"${item.title}\" is not playable")
            return
        }
        selectOrConnect(device, pendingItem = playable)
    }

    fun chooseProtocol(option: DiscoveredDevice) {
        val pending = _protocolChoiceState.value?.pendingItem
        _protocolChoiceState.value = null
        connectInternal(option.copy(alternatives = emptyList()), pendingItem = pending)
    }

    fun dismissProtocolChoice() {
        if (_protocolChoiceState.value != null) {
            Diag.log(
                TAG,
                "dewidebug nearby protocol chooser dismissed for \"${_protocolChoiceState.value?.device?.name}\"",
            )
            _protocolChoiceState.value = null
        }
    }

    private fun selectOrConnect(device: DiscoveredDevice, pendingItem: PlayableItem?) {
        if (device.alternatives.isNotEmpty()) {
            val options = device.allOptions
            val item = pendingItem ?: sends.waitingFor(options)
            Diag.log(
                TAG,
                "dewidebug nearby opening protocol chooser for \"${device.name}\": " +
                    options.joinToString { it.protocol.name },
            )
            giveUp("\"${device.name}\" was tapped, which asks how to connect")
            _protocolChoiceState.value = NearbyProtocolChoice(
                device = device,
                options = options,
                pendingItem = item,
            )
            return
        }
        connectInternal(device, pendingItem = pendingItem)
    }

    fun submitPin(pin: String, choice: StayChoice? = null) = pins.submit(pin, choice)

    /** Null is "not now": the TV stays as it is, and is asked about when it is next chosen. */
    fun answerWhoseTv(choice: StayChoice?) = pins.submit(pin = "", choice)

    fun retryPairing() = pins.retry()

    fun cancelPairing() {
        if (pairingState.value != null) giveUp("its PIN was not typed")
    }

    fun disconnect() {
        Diag.log(TAG, "dewidebug nearby disconnect requested from UI")
        sends.giveUp("it was let go")
        playbackController.disconnectNearby()
    }

    fun giveUp(why: String) = sends.giveUp(why)

    private fun connectInternal(device: DiscoveredDevice, pendingItem: PlayableItem?) {
        Diag.log(
            TAG,
            "dewidebug nearby tap: name=\"${device.name}\" protocol=${device.protocol} " +
                "host=${device.host}:${device.port} pendingItem=${pendingItem?.item?.id?.value ?: "none"}",
        )
        sends.choose(device, pendingItem)
    }

    companion object {
        private const val TAG = "nearby-cast"

        fun credentialKey(device: DiscoveredDevice): String =
            device.deviceId?.takeIf { it.isNotBlank() } ?: device.host
    }
}
