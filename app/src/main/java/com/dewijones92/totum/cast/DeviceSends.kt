package com.dewijones92.totum.cast

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.operations.Operations
import com.dewijones92.totum.operations.showing
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.cast.airplay.HapCredentials
import com.dewijones92.totum.playback.cast.discovery.DiscoveredDevice
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class DeviceSendPorts(
    val starts: CastStarts,
    val operations: Operations?,
    val connecting: (device: String) -> String,
    val settleHandOver: suspend () -> Unit,
    val playsAskedFor: StateFlow<Long>,
    val homeDevicePicks: StateFlow<Long>,
)

/**
 * The device chosen on this phone, until it is connected and has the item chosen for it. One device at a time, whatever
 * kind it is: the wait is in the progress strip with Cancel, a failure is said with Try again and changes nothing here,
 * and a newer choice wins.
 */
class DeviceSends(
    scanner: NearbyScanner,
    private val ports: DeviceSendPorts,
    private val playback: PlaybackController,
    private val selectPhoneTarget: () -> Unit,
    private val play: suspend (PlayableItem) -> Unit,
    private val scope: CoroutineScope,
) {
    private class Send(val road: SendRoad, var item: PlayableItem?, val insteadOf: Set<String>) {
        var job: Job? = null

        @Volatile var connected = false
        var playsBefore = 0L
        var devicePicksBefore = 0L

        /** Without an item the service was told to go on with what plays, so one that comes later needs a new try. */
        fun takes(next: SendRoad, nextItem: PlayableItem?): Boolean =
            road.id == next.id && (road.loadedMovesFirst || nextItem == null || item != null)
    }

    private class Unsent(val problem: CastStartEnd.Problem, val road: SendRoad, val item: PlayableItem?)

    val starts: CastStarts get() = ports.starts

    private val roads = SendRoads(scanner, playback, ports)

    private var sending: Send? = null

    /** The last failure of each device: two of them can be waiting to be read, each with its own Try again. */
    private val unsent = HashMap<String, Unsent>()

    /** Not while only a device was chosen: then what is loaded moves over, and nothing else is coming. */
    val itemOnItsWay: Boolean @Synchronized get() = sending?.item != null

    @Synchronized
    fun waitingFor(devices: List<DiscoveredDevice>): PlayableItem? =
        sending?.takeIf { now -> devices.any { roads.to(it, credentials = null).id == now.road.id } }?.item

    fun choose(device: DiscoveredDevice, credentials: HapCredentials?, item: PlayableItem?) =
        choose(roads.to(device, credentials), item)

    @Synchronized
    private fun choose(road: SendRoad, item: PlayableItem?) {
        val now = sending
        if (now != null && now.takes(road, item)) {
            tappedAgain(now, item)
            Diag.log(TAG, "dewidebug ${road.device} was tapped again: one try, for ${now.item.named()}")
            return
        }
        giveUp("\"${road.device}\" was chosen")
        val send = Send(road, item, insteadOf = now?.let { it.insteadOf + it.road.device }.orEmpty())
        noteWhatIsChosen(send)
        sending = send
        send.job = scope.launch(start = CoroutineStart.LAZY) { carryOut(send) }.also { it.start() }
    }

    private fun tappedAgain(send: Send, item: PlayableItem?) {
        if (send.connected) selectPhoneTarget()
        send.devicePicksBefore = ports.homeDevicePicks.value
        if (item == null) return
        send.item = item
        send.playsBefore = ports.playsAskedFor.value
    }

    private fun noteWhatIsChosen(send: Send) {
        send.playsBefore = ports.playsAskedFor.value
        send.devicePicksBefore = ports.homeDevicePicks.value
    }

    /** The service is told in any case: it may still connect to a device that nothing waits for here. */
    @Synchronized
    fun giveUp(why: String) {
        val old = sending
        sending = null
        if (old != null) {
            Diag.log(TAG, "dewidebug the start on ${old.road.device} is given up, with ${old.item.named()}: $why")
            old.job?.cancel(CancellationException(why))
            if (!old.connected) old.road.letGo(why)
        }
        playback.abandonNearbyConnect(why)
    }

    fun tryAgain(problem: CastStartEnd.Problem) {
        val before = synchronized(this) { unsent[problem.device]?.takeIf { it answersTo problem } }
        Diag.log(TAG, "dewidebug try again on ${problem.device}, for ${before?.item.named()}")
        choose(before?.road ?: roads.again(problem), before?.item)
    }

    /**
     * An older message of the same device brings what was chosen for it since. Not for a Chromecast: that can also have
     * been started without this class, with the Cast button, and then no item was chosen at all.
     */
    private infix fun Unsent.answersTo(asked: CastStartEnd.Problem): Boolean =
        problem == asked || asked.trouble == CastTrouble.NOT_REACHED

    private suspend fun carryOut(send: Send) {
        val road = send.road
        try {
            val end = ports.operations.showing("cast-start", ports.connecting(road.device)) {
                val wasThere = road.isThere()
                val end = road.connect(send.insteadOf) { send.item != null }
                send.connected = end is CastStartEnd.Connected
                if (send.connected) arrived(send, wasThere)
                end
            }
            if (!send.connected) notConnected(send, end)
        } catch (cancelled: CancellationException) {
            synchronized(this) { if (sending === send) giveUp(cancelled.message ?: "cancelled") }
            throw cancelled
        }
        val item = handedOver(send) ?: return
        Diag.log(TAG, "dewidebug ${road.device} is connected; playing ${item.named()} on it")
        play(item)
    }

    private suspend fun arrived(send: Send, wasThere: Boolean) {
        if (droppedForNewer(send)) return
        selectPhoneTarget()
        noteWhatIsChosen(send)
        val somethingMovesOver = !wasThere && send.road.loadedMovesFirst && playback.state.value != null
        if (!somethingMovesOver || send.item == null) return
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
                "[chosen=${send.road.device}, connected then=$tv, now=$now]",
        )
        send.item = null
    }

    private fun droppedForNewer(send: Send): Boolean {
        val plays = ports.playsAskedFor.value - send.playsBefore
        val devicePicks = ports.homeDevicePicks.value - send.devicePicksBefore
        val homeDeviceChosen = devicePicks != 0L
        if (!homeDeviceChosen && (plays == 0L || send.item == null)) return false
        Diag.log(
            TAG,
            "dewidebug ${send.item.named()} is not played on ${send.road.device}: something newer was chosen " +
                "meanwhile [plays asked for=$plays, home devices picked or played on=$devicePicks]",
        )
        send.item = null
        return homeDeviceChosen
    }

    @Synchronized
    private fun handedOver(send: Send): PlayableItem? {
        if (sending !== send) return null
        sending = null
        return send.item
    }

    @Synchronized
    private fun notConnected(send: Send, end: CastStartEnd) {
        val device = send.road.device
        Diag.log(TAG, "dewidebug nothing was started: $device ended as $end, with ${send.item.named()} chosen")
        if (sending !== send) return
        if (end is CastStartEnd.Problem) unsent[end.device] = Unsent(end, send.road, send.item)
        if (end is CastStartEnd.LeftForAnother && send.item != null) {
            playback.abandonNearbyConnect("${end.other} was chosen")
        }
        send.item = null
    }

    private companion object {
        const val TAG = "cast"
    }
}

private fun PlayableItem?.named(): String = this?.item?.id?.value ?: "no item"
