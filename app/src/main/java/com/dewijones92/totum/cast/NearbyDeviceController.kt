package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaItem
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.toPlayableOrNull
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class NearbyProtocolChoice(
    val device: DiscoveredDevice,
    val options: List<DiscoveredDevice>,
    val pendingItem: PlayableItem?,
)

sealed interface NearbyPairingUiState {
    val device: DiscoveredDevice

    data class Starting(override val device: DiscoveredDevice) : NearbyPairingUiState
    data class AwaitingPin(override val device: DiscoveredDevice) : NearbyPairingUiState
    data class Verifying(override val device: DiscoveredDevice) : NearbyPairingUiState
    data class Failed(override val device: DiscoveredDevice, val reason: String) : NearbyPairingUiState
}

/**
 * Coordinates tapping any discovered nearby LAN device across Totum TV, Chromecast, DLNA, and AirPlay,
 * including in-app PIN pairing for a Totum TV or an AirPlay receiver this phone does not know yet.
 */
@Suppress("LongParameterList")
class NearbyDeviceController(
    scanner: NearbyScanner,
    private val credentials: AirPlayCredentialStore,
    private val playbackController: PlaybackController,
    private val selectPhoneTarget: () -> Unit,
    private val playOnPhone: suspend (PlayableItem) -> Unit,
    chromecast: ChromecastPorts,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val tvs: PairedTvs,
    private val pairingFactory: (DiscoveredDevice) -> NearbyPairing = { nearbyPairing(it, tvs) },
) {
    val chromecasts: ChromecastSends =
        ChromecastSends(scanner, chromecast, playbackController, selectPhoneTarget, playOnPhone, scope)

    val devices: StateFlow<List<DiscoveredDevice>> = scanner.devices
    val vpnBlockingLan: StateFlow<Boolean> = scanner.vpnBlockingLan
    val connectedDeviceName: StateFlow<String?> = playbackController.nearbyDeviceName
    val problem: StateFlow<String?> = playbackController.nearbyProblem

    private val _pairingState = MutableStateFlow<NearbyPairingUiState?>(null)
    val pairingState: StateFlow<NearbyPairingUiState?> = _pairingState.asStateFlow()

    private val _protocolChoiceState = MutableStateFlow<NearbyProtocolChoice?>(null)
    val protocolChoiceState: StateFlow<NearbyProtocolChoice?> = _protocolChoiceState.asStateFlow()

    @Volatile
    private var activeSession: NearbyPairing? = null

    @Volatile
    private var pendingItemAfterPairing: PlayableItem? = null

    private var pairingJob: Job? = null

    fun isPaired(device: DiscoveredDevice): Boolean = when (device.protocol) {
        DiscoveredProtocol.TOTUM_TV -> tvs.secretFor(device.deviceId.orEmpty()) != null
        DiscoveredProtocol.AIRPLAY -> !device.requiresPairing || credentials.load(credentialKey(device)) != null
        DiscoveredProtocol.CHROMECAST, DiscoveredProtocol.DLNA -> true
    }

    fun connect(device: DiscoveredDevice) {
        selectOrConnect(device, pendingItem = null)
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
            Diag.log(
                TAG,
                "dewidebug nearby opening protocol chooser for \"${device.name}\": " +
                    options.joinToString { it.protocol.name },
            )
            playbackController.abandonNearbyConnect("\"${device.name}\" was tapped, which asks how to connect")
            chromecasts.giveUp("\"${device.name}\" was tapped, which asks how to connect")
            _protocolChoiceState.value = NearbyProtocolChoice(
                device = device,
                options = options,
                pendingItem = pendingItem,
            )
            return
        }
        connectInternal(device, pendingItem = pendingItem)
    }

    fun submitPin(pin: String) {
        val trimmed = pin.trim()
        val state = _pairingState.value ?: return
        val device = state.device
        val session = activeSession
        if (session == null) {
            Diag.log(TAG, "dewidebug nearby submitPin with no open session for \"${device.name}\"; restarting")
            startPairing(device, pendingItemAfterPairing)
            return
        }
        pairingJob?.cancel()
        _pairingState.value = NearbyPairingUiState.Verifying(device)
        pairingJob = scope.launch {
            val result = withContext(ioDispatcher) {
                runCatching { session.finish(trimmed) }
            }
            closeActiveSession()
            result.onSuccess { creds ->
                creds?.let { credentials.save(credentialKey(device), it) }
                val item = pendingItemAfterPairing
                pendingItemAfterPairing = null
                _pairingState.value = null
                Diag.log(TAG, "dewidebug nearby paired with \"${device.name}\"; connecting now")
                connectAndMaybePlay(device, creds, item)
            }.onFailure { err ->
                val reason = err.message?.takeIf { it.isNotBlank() } ?: "Wrong PIN or pairing refused"
                Diag.warn(TAG, "dewidebug nearby PIN verification failed for \"${device.name}\": $reason")
                _pairingState.value = NearbyPairingUiState.Failed(device, reason)
            }
        }
    }

    fun retryPairing() {
        val device = _pairingState.value?.device ?: return
        Diag.log(TAG, "dewidebug nearby retrying pairing for \"${device.name}\"")
        startPairing(device, pendingItemAfterPairing)
    }

    fun cancelPairing() {
        pairingJob?.cancel()
        pairingJob = null
        closeActiveSession()
        pendingItemAfterPairing = null
        if (_pairingState.value != null) {
            Diag.log(TAG, "dewidebug nearby pairing cancelled for \"${_pairingState.value?.device?.name}\"")
            _pairingState.value = null
        }
    }

    fun disconnect() {
        Diag.log(TAG, "dewidebug nearby disconnect requested from UI")
        playbackController.disconnectNearby()
    }

    private fun connectInternal(device: DiscoveredDevice, pendingItem: PlayableItem?) {
        Diag.log(
            TAG,
            "dewidebug nearby tap: name=\"${device.name}\" protocol=${device.protocol} " +
                "host=${device.host}:${device.port} pendingItem=${pendingItem?.item?.id?.value ?: "none"}",
        )
        playbackController.abandonNearbyConnect("\"${device.name}\" was chosen")
        if (device.protocol != DiscoveredProtocol.CHROMECAST) {
            chromecasts.giveUp("\"${device.name}\" was chosen")
            selectPhoneTarget()
        }
        when (device.protocol) {
            DiscoveredProtocol.CHROMECAST -> chromecasts.choose(device.name, device.routeId, pendingItem)
            DiscoveredProtocol.DLNA -> {
                connectAndMaybePlay(device, creds = null, pendingItem = pendingItem)
            }
            DiscoveredProtocol.TOTUM_TV -> {
                if (isPaired(device)) {
                    connectAndMaybePlay(device, creds = null, pendingItem = pendingItem)
                } else {
                    startPairing(device, pendingItem)
                }
            }
            DiscoveredProtocol.AIRPLAY -> {
                val saved = credentials.load(credentialKey(device))
                if (saved != null || !device.requiresPairing) {
                    connectAndMaybePlay(device, creds = saved, pendingItem = pendingItem)
                } else {
                    startPairing(device, pendingItem)
                }
            }
        }
    }

    private fun connectAndMaybePlay(
        device: DiscoveredDevice,
        creds: HapCredentials?,
        pendingItem: PlayableItem?,
    ) {
        playbackController.connectNearby(
            device = device,
            credentials = creds,
            requestItemIfIdle = pendingItem == null,
        )
        if (pendingItem != null) {
            scope.launch {
                val connected = withTimeoutOrNull(CONNECT_WAIT_MS) {
                    playbackController.nearbyDeviceName.first { it == device.name }
                }
                if (connected != null && playbackController.nearbyProblem.value == null) {
                    Diag.log(
                        TAG,
                        "dewidebug nearby \"${device.name}\" connected; playing ${pendingItem.item.id.value}",
                    )
                    playOnPhone(pendingItem)
                } else {
                    Diag.warn(
                        TAG,
                        "dewidebug nearby \"${device.name}\" did not connect in time for " +
                            "${pendingItem.item.id.value} (problem=${playbackController.nearbyProblem.value})",
                    )
                }
            }
        }
    }

    private fun startPairing(device: DiscoveredDevice, pendingItem: PlayableItem?) {
        pairingJob?.cancel()
        closeActiveSession()
        pendingItemAfterPairing = pendingItem
        _pairingState.value = NearbyPairingUiState.Starting(device)
        val where = "${device.host}:${device.port}"
        Diag.log(TAG, "dewidebug nearby starting ${device.protocol} PIN pairing for \"${device.name}\" ($where)")
        pairingJob = scope.launch {
            val handle = pairingFactory(device)
            val result = withContext(ioDispatcher) {
                runCatching { handle.begin() }
            }
            result.onSuccess {
                activeSession = handle
                _pairingState.value = NearbyPairingUiState.AwaitingPin(device)
                Diag.log(TAG, "dewidebug nearby PIN prompt active on \"${device.name}\"")
            }.onFailure { err ->
                runCatching { handle.close() }
                val reason = err.message?.takeIf { it.isNotBlank() } ?: "Could not start pairing"
                Diag.warn(TAG, "dewidebug nearby pairing begin failed for \"${device.name}\": $reason")
                _pairingState.value = NearbyPairingUiState.Failed(device, reason)
            }
        }
    }

    private fun closeActiveSession() {
        val old = activeSession
        activeSession = null
        if (old != null) runCatching { old.close() }
    }

    companion object {
        private const val TAG = "nearby-cast"
        private const val CONNECT_WAIT_MS = 6_000L

        fun credentialKey(device: DiscoveredDevice): String =
            device.deviceId?.takeIf { it.isNotBlank() } ?: device.host
    }
}
