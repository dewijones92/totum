package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch

internal class NearbySends(
    private val playback: PlaybackController,
    private val ports: ChromecastPorts,
    private val play: suspend (PlayableItem) -> Unit,
    private val scope: CoroutineScope,
) {
    private enum class End { CONNECTED, FAILED, OVERTAKEN }

    private class Send(val device: DiscoveredDevice, val item: PlayableItem) {
        var job: Job? = null
        val named: String get() = item.item.id.value
    }

    private var sending: Send? = null

    val itemOnItsWay: Boolean @Synchronized get() = sending != null

    @Synchronized
    fun waitingFor(device: DiscoveredDevice): PlayableItem? = sending?.takeIf { it.device.id == device.id }?.item

    @Synchronized
    fun connect(device: DiscoveredDevice, credentials: HapCredentials?, item: PlayableItem?) {
        stopWaiting("\"${device.name}\" was chosen")
        val ends = endsFor(device)
        playback.connectNearby(device = device, credentials = credentials, requestItemIfIdle = item == null)
        if (item == null) return
        val send = Send(device, item)
        sending = send
        send.job = scope.launch(start = CoroutineStart.LAZY) { carryOut(send, ends) }.also { it.start() }
    }

    fun giveUp(why: String) {
        stopWaiting(why)
        playback.abandonNearbyConnect(why)
    }

    @Synchronized
    private fun stopWaiting(why: String) {
        val old = sending ?: return
        sending = null
        Diag.log(TAG, "dewidebug ${old.named} no longer waits for \"${old.device.name}\": $why")
        old.job?.cancel(CancellationException(why))
    }

    private fun endsFor(device: DiscoveredDevice): Flow<End> {
        val connection = playback.nearbyConnection.value
        val miss = playback.nearbyMiss.value
        val plays = ports.playsAskedFor.value
        val picks = ports.homeDevicePicks.value
        val castTo = playback.castDevice.value
        return merge(
            playback.nearbyConnection.filter { it != connection && it?.deviceId == device.id }.map { End.CONNECTED },
            playback.nearbyMiss.filter { it != miss && it?.deviceId == device.id }.map { End.FAILED },
            ports.playsAskedFor.filter { it != plays }.map { End.OVERTAKEN },
            ports.homeDevicePicks.filter { it != picks }.map { End.OVERTAKEN },
            playback.castDevice.filter { it != null && it != castTo && it != device.name }.map { End.OVERTAKEN },
        )
    }

    private suspend fun carryOut(send: Send, ends: Flow<End>) {
        val end = ends.first()
        if (!stillWaiting(send)) return
        val tv = "\"${send.device.name}\""
        when (end) {
            End.CONNECTED -> {
                Diag.log(TAG, "dewidebug nearby $tv connected; playing ${send.named}")
                play(send.item)
            }
            End.FAILED -> Diag.warn(
                TAG,
                "dewidebug nearby $tv did not connect, so ${send.named} is not played " +
                    "(problem=${playback.nearbyProblem.value})",
            )
            End.OVERTAKEN -> {
                Diag.log(TAG, "dewidebug ${send.named} is not played on $tv: something newer was chosen meanwhile")
                playback.abandonNearbyConnect("something newer was chosen")
            }
        }
    }

    @Synchronized
    private fun stillWaiting(send: Send): Boolean {
        if (sending !== send) return false
        sending = null
        return true
    }

    private companion object {
        const val TAG = "nearby-cast"
    }
}
