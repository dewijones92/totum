package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.showing
import com.dewijones92.totum.playback.PlaybackController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class ChromecastPorts(
    val starts: CastStarts,
    val operations: Operations?,
    val connecting: (device: String) -> String,
    val settleHandOver: suspend () -> Unit,
    val playsAskedFor: () -> Long,
    val homeDevice: () -> String?,
)

class ChromecastSends(
    private val scanner: NearbyScanner,
    private val ports: ChromecastPorts,
    private val playback: PlaybackController,
    private val selectPhoneTarget: () -> Unit,
    private val play: suspend (PlayableItem) -> Unit,
    private val scope: CoroutineScope,
) {
    private class Send(val device: String, val routeId: String?, var item: PlayableItem?) {
        var job: Job? = null
        var connected = false
        var playsBefore = 0L
        var homeDeviceBefore: String? = null
    }

    private class Unsent(val problem: CastStartEnd.Problem, val send: Send)

    val starts: CastStarts get() = ports.starts

    private var sending: Send? = null
    private var unsent: Unsent? = null

    @Synchronized
    fun choose(device: String, routeId: String?, item: PlayableItem?) {
        val now = sending
        if (now != null && now.routeId == routeId && now.device == device) {
            tappedAgain(now, item)
            Diag.log(TAG, "dewidebug $device was tapped again while it connects: one try, for ${now.item.named()}")
            return
        }
        giveUp("$device was chosen")
        unsent = null
        val send = Send(device, routeId, item)
        noteWhatIsChosen(send)
        sending = send
        send.job = scope.launch(start = CoroutineStart.LAZY) { carryOut(send) }.also { it.start() }
    }

    private fun tappedAgain(send: Send, item: PlayableItem?) {
        if (send.connected) selectPhoneTarget()
        send.homeDeviceBefore = ports.homeDevice()
        if (item == null) return
        send.item = item
        send.playsBefore = ports.playsAskedFor()
    }

    private fun noteWhatIsChosen(send: Send) {
        send.playsBefore = ports.playsAskedFor()
        send.homeDeviceBefore = ports.homeDevice()
    }

    @Synchronized
    fun giveUp(why: String) {
        val old = sending ?: return
        sending = null
        Diag.log(TAG, "dewidebug the start on ${old.device} is given up: $why")
        old.job?.cancel(CancellationException(why))
    }

    fun tryAgain(problem: CastStartEnd.Problem) {
        val before = synchronized(this) { unsent?.takeIf { it.problem == problem }?.send }
        Diag.log(TAG, "dewidebug try again on ${problem.device}, for ${before?.item.named()}")
        choose(problem.device, before?.routeId ?: problem.routeId, before?.item)
    }

    private suspend fun carryOut(send: Send) {
        try {
            val end = ports.operations.showing("cast-start", ports.connecting(send.device)) {
                val wasThere = ports.starts.device.value.equals(send.device, ignoreCase = true)
                val start = ports.starts.connect(send.device, CastStarts.WAIT_MS) {
                    send.routeId != null && scanner.selectChromecastRoute(send.routeId)
                }
                send.connected = start is CastStartEnd.Connected
                if (send.connected) arrived(send, wasThere)
                start
            }
            if (!send.connected) notConnected(send, end)
        } catch (cancelled: CancellationException) {
            if (!send.connected) {
                ports.starts.letGo(send.device, cancelled.message ?: "cancelled")
                send.routeId?.let(scanner::letGoOfChromecastRoute)
            }
            handedOver(send)
            throw cancelled
        }
        val item = handedOver(send) ?: return
        Diag.log(TAG, "dewidebug ${send.device} is connected; playing ${item.named()} on it")
        play(item)
    }

    private suspend fun arrived(send: Send, wasThere: Boolean) {
        if (droppedForNewer(send)) return
        selectPhoneTarget()
        noteWhatIsChosen(send)
        if (wasThere || send.item == null || playback.state.value == null) return
        val tv = ports.starts.device.value
        ports.settleHandOver()
        droppedForNewer(send)
        dropIfTheTvIsGone(send, tv)
    }

    private fun dropIfTheTvIsGone(send: Send, tv: String?) {
        val now = ports.starts.device.value
        if (send.item == null || (tv != null && now == tv)) return
        Diag.log(
            TAG,
            "dewidebug ${send.item.named()} is not played: the TV that was connected is not there any more " +
                "[chosen=${send.device}, connected then=$tv, now=$now]",
        )
        send.item = null
    }

    private fun droppedForNewer(send: Send): Boolean {
        val plays = ports.playsAskedFor() - send.playsBefore
        val homeDevice = ports.homeDevice()
        val anotherDevice = homeDevice != send.homeDeviceBefore
        if (!anotherDevice && (plays == 0L || send.item == null)) return false
        Diag.log(
            TAG,
            "dewidebug ${send.item.named()} is not played on ${send.device}: something newer was chosen meanwhile " +
                "[plays asked for=$plays, home device ${send.homeDeviceBefore} -> $homeDevice]",
        )
        send.item = null
        return anotherDevice
    }

    @Synchronized
    private fun handedOver(send: Send): PlayableItem? {
        if (sending !== send) return null
        sending = null
        return send.item
    }

    @Synchronized
    private fun notConnected(send: Send, end: CastStartEnd) {
        if (end is CastStartEnd.Problem) unsent = Unsent(end, Send(send.device, send.routeId, send.item))
        Diag.log(TAG, "dewidebug nothing was started: ${send.device} ended as $end, with ${send.item.named()} chosen")
        send.item = null
    }

    private fun PlayableItem?.named(): String = this?.item?.id?.value ?: "no item"

    private companion object {
        const val TAG = "cast"
    }
}
