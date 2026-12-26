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
    }

    private class Unsent(val problem: CastStartEnd.Problem, val send: Send)

    val starts: CastStarts get() = ports.starts

    private var sending: Send? = null
    private var unsent: Unsent? = null

    @Synchronized
    fun choose(device: String, routeId: String?, item: PlayableItem?) {
        val now = sending
        if (now != null && now.routeId == routeId && now.device == device) {
            if (item != null) now.item = item
            Diag.log(TAG, "dewidebug $device was tapped again while it connects: one try, for ${now.item.named()}")
            return
        }
        giveUp("$device was chosen")
        unsent = null
        val send = Send(device, routeId, item)
        sending = send
        send.job = scope.launch(start = CoroutineStart.LAZY) { carryOut(send) }.also { it.start() }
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
        val wasThere = ports.starts.device.value.equals(send.device, ignoreCase = true)
        val end = try {
            ports.operations.showing("cast-start", ports.connecting(send.device)) {
                ports.starts.connect(send.device, CastStarts.WAIT_MS) {
                    send.routeId != null && scanner.selectChromecastRoute(send.routeId)
                }
            }
        } catch (cancelled: CancellationException) {
            ports.starts.letGo(send.device, cancelled.message ?: "cancelled")
            send.routeId?.let(scanner::letGoOfChromecastRoute)
            synchronized(this) { if (sending === send) sending = null }
            throw cancelled
        }
        val item = finished(send, end)
        if (end !is CastStartEnd.Connected) return
        selectPhoneTarget()
        if (item == null) return
        if (!wasThere && playback.state.value != null) ports.settleHandOver()
        Diag.log(TAG, "dewidebug ${send.device} is connected; playing ${item.named()} on it")
        play(item)
    }

    @Synchronized
    private fun finished(send: Send, end: CastStartEnd): PlayableItem? {
        if (sending === send) sending = null
        if (end is CastStartEnd.Connected) return send.item
        if (end is CastStartEnd.Problem) unsent = Unsent(end, send)
        Diag.log(TAG, "dewidebug nothing was started: ${send.device} ended as $end, with ${send.item.named()} chosen")
        return null
    }

    private fun PlayableItem?.named(): String = this?.item?.id?.value ?: "no item"

    private companion object {
        const val TAG = "cast"
    }
}
