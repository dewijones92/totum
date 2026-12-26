package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import com.dewijones92.totum.playback.cast.discovery.DiscoveredProtocol
import com.dewijones92.totum.playback.cast.tv.PairedTvs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface NearbyPairingUiState {
    val device: DiscoveredDevice

    data class Starting(override val device: DiscoveredDevice) : NearbyPairingUiState
    data class AwaitingPin(override val device: DiscoveredDevice) : NearbyPairingUiState
    data class Verifying(override val device: DiscoveredDevice) : NearbyPairingUiState
    data class Failed(override val device: DiscoveredDevice, val reason: String) : NearbyPairingUiState
}

internal class PinPairing(
    private val credentials: AirPlayCredentialStore,
    private val tvs: PairedTvs,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher,
    private val pairingFactory: (DiscoveredDevice) -> NearbyPairing,
) {
    private class Asking(val device: DiscoveredDevice) {
        val answers = Channel<String>(Channel.CONFLATED)
    }

    private val shown = MutableStateFlow<NearbyPairingUiState?>(null)
    val state: StateFlow<NearbyPairingUiState?> = shown.asStateFlow()

    private var asking: Asking? = null

    fun isPaired(device: DiscoveredDevice): Boolean = when (device.protocol) {
        DiscoveredProtocol.TOTUM_TV -> tvs.secretFor(device.deviceId.orEmpty()) != null
        DiscoveredProtocol.AIRPLAY -> !device.requiresPairing || credentialsOf(device) != null
        DiscoveredProtocol.CHROMECAST, DiscoveredProtocol.DLNA -> true
    }

    suspend fun paired(device: DiscoveredDevice): HapCredentials? {
        if (!isPaired(device)) askFor(device)
        return if (device.protocol == DiscoveredProtocol.AIRPLAY) credentialsOf(device) else null
    }

    fun submit(pin: String) = answer(pin.trim())

    fun retry() {
        if (shown.value is NearbyPairingUiState.Failed) answer("")
    }

    @Synchronized
    fun letGo(device: DiscoveredDevice) {
        asking?.takeIf { it.device.id == device.id }?.let(::end)
    }

    private fun credentialsOf(device: DiscoveredDevice): HapCredentials? =
        credentials.load(NearbyDeviceController.credentialKey(device))

    @Synchronized
    private fun answer(words: String) {
        val mine = asking ?: return
        shown.value = when (shown.value) {
            is NearbyPairingUiState.AwaitingPin -> NearbyPairingUiState.Verifying(mine.device)
            is NearbyPairingUiState.Failed -> NearbyPairingUiState.Starting(mine.device)
            else -> return
        }
        mine.answers.trySend(words)
    }

    private suspend fun askFor(device: DiscoveredDevice) {
        val mine = Asking(device)
        synchronized(this) {
            asking?.let(::end)
            asking = mine
        }
        try {
            while (!pairs(mine)) {
                mine.answers.receive()
                Diag.log(TAG, "dewidebug nearby retrying pairing for \"${device.name}\"")
            }
        } finally {
            end(mine)
        }
    }

    private suspend fun pairs(mine: Asking): Boolean {
        val device = mine.device
        show(mine, NearbyPairingUiState.Starting(device))
        val where = "${device.host}:${device.port}"
        Diag.log(TAG, "dewidebug nearby starting ${device.protocol} PIN pairing for \"${device.name}\" ($where)")
        val session = pairingFactory(device)
        try {
            val begun = apart { session.begin() }
            if (begun.isFailure) return failed(mine, begun, "Could not start pairing")
            show(mine, NearbyPairingUiState.AwaitingPin(device))
            Diag.log(TAG, "dewidebug nearby PIN prompt active on \"${device.name}\"")
            val pin = mine.answers.receive()
            val finished = apart { session.finish(pin) }
            if (finished.isFailure) return failed(mine, finished, "Wrong PIN or pairing refused")
            finished.getOrNull()?.let { credentials.save(NearbyDeviceController.credentialKey(device), it) }
            Diag.log(TAG, "dewidebug nearby paired with \"${device.name}\"; connecting now")
            return true
        } finally {
            scope.launch(ioDispatcher) { runCatching { session.close() } }
        }
    }

    private suspend fun <T> apart(block: () -> T): Result<T> = scope.async(ioDispatcher) { runCatching(block) }.await()

    private fun failed(mine: Asking, result: Result<*>, otherwise: String): Boolean {
        val reason = result.exceptionOrNull()?.message?.takeIf { it.isNotBlank() } ?: otherwise
        Diag.warn(TAG, "dewidebug nearby pairing with \"${mine.device.name}\" failed: $reason")
        show(mine, NearbyPairingUiState.Failed(mine.device, reason))
        return false
    }

    @Synchronized
    private fun show(mine: Asking, now: NearbyPairingUiState) {
        if (asking === mine) shown.value = now
    }

    @Synchronized
    private fun end(mine: Asking) {
        if (asking !== mine) return
        asking = null
        shown.value = null
        Diag.log(TAG, "dewidebug nearby asks for no PIN of \"${mine.device.name}\" any more")
    }

    private companion object {
        const val TAG = "nearby-cast"
    }
}
