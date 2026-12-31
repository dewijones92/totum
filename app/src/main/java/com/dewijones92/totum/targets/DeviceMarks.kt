package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.history.PlayedOn
import com.dewijones92.totum.data.targets.OnDevice
import com.dewijones92.totum.data.targets.OnDeviceState
import com.dewijones92.totum.data.targets.PlayOn
import com.dewijones92.totum.data.targets.PlayOnOption
import com.dewijones92.totum.data.targets.Target
import com.dewijones92.totum.data.targets.TargetColours
import com.dewijones92.totum.data.targets.TargetPlacement
import com.dewijones92.totum.data.targets.TargetState
import com.dewijones92.totum.data.targets.markLabel
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn

enum class DeviceMarkState { STARTING, PLAYING, PAUSED, PLAYED }

data class DeviceMark(
    val deviceId: String,
    val label: String,
    val colour: Long,
    val state: DeviceMarkState = DeviceMarkState.PLAYING,
    val positionMs: Long = 0,
)

/** What this phone's own queue is at. [castTo] is the nearby device it plays on, when it is not played here. */
data class PhoneNow(
    val itemId: String,
    val playing: Boolean,
    val castTo: String? = null,
    val starting: Boolean = false,
)

fun PlaybackState?.phoneNow(): PhoneNow? = this?.let {
    PhoneNow(itemId.value, isPlaying, castDeviceName ?: UNNAMED.takeIf { onCastDevice }, starting = castLoading)
}

/** The nearby device this phone's queue plays on, whichever way it is sent there. */
fun PlaybackController.castTo(): String? =
    castDevice.value ?: nearbyDeviceName.value ?: UNNAMED.takeIf { state.value?.onCastDevice == true }

/** How tall a picture may be where this phone's queue plays: [here] on this phone, any height on another device. */
fun PlaybackController.tallestWhereItPlays(here: Int?): Int? = here.takeIf { castTo() == null }

/** What the history says a play of this phone's queue was heard or seen on. */
fun TargetsRepository.queuePlayedOn(castTo: String?): PlayedOn? = when {
    castTo != null -> PlayedOn(CAST_DEVICE_ID, castLabel(castTo))
    available -> PlayedOn(PlayOn.phone.id, PlayOn.phone.markLabel())
    else -> null
}

/** A nearby device has no colour of its own: it plays this phone's queue, so it wears this phone's. */
private fun colourOf(colours: Map<String, Long>, deviceId: String): Long =
    TargetColours.of(colours, if (deviceId == CAST_DEVICE_ID) TargetColours.PHONE_ID else deviceId)

private fun castLabel(name: String): String = "📺 $name"

const val CAST_DEVICE_ID = "nearby"
private const val UNNAMED = "the TV"

object DeviceMarkRules {

    fun marks(
        onDevices: Map<String, OnDevice>,
        options: List<PlayOnOption>,
        colours: Map<String, Long>,
        phone: PhoneNow?,
        playedOn: Map<String, PlayedOn> = emptyMap(),
    ): Map<String, DeviceMark> {
        val result = LinkedHashMap<String, DeviceMark>()
        if (options.size > 1 || phone?.castTo != null) {
            liveMarks(onDevices, colours, phone).forEach { (itemId, mark) -> result.putIfAbsent(itemId, mark) }
        }
        playedOn.forEach { (itemId, on) ->
            result.putIfAbsent(
                itemId,
                DeviceMark(on.deviceId, on.label, colourOf(colours, on.deviceId), DeviceMarkState.PLAYED),
            )
        }
        return result
    }

    private fun liveMarks(
        onDevices: Map<String, OnDevice>,
        colours: Map<String, Long>,
        phone: PhoneNow?,
    ): List<Pair<String, DeviceMark>> {
        val devices = onDevices.map { (itemId, on) ->
            itemId to markOf(on.target, colours, on.state.asMarkState(), on.positionMs)
        }
        val here = phone?.let { listOf(it.itemId to it.mark(colours)) }.orEmpty()
        return (devices + here).sortedBy { (_, mark) -> mark.state.ordinal }
    }

    private fun PhoneNow.mark(colours: Map<String, Long>): DeviceMark {
        val state = when {
            castTo != null && starting -> DeviceMarkState.STARTING
            playing -> DeviceMarkState.PLAYING
            else -> DeviceMarkState.PAUSED
        }
        if (castTo == null) return markOf(PlayOn.phone, colours, state, 0)
        return DeviceMark(CAST_DEVICE_ID, castLabel(castTo), colourOf(colours, CAST_DEVICE_ID), state)
    }

    private fun markOf(target: Target, colours: Map<String, Long>, state: DeviceMarkState, positionMs: Long) =
        DeviceMark(target.id, target.markLabel(), TargetColours.of(colours, target.id), state, positionMs)

    private fun OnDeviceState.asMarkState(): DeviceMarkState = when (this) {
        OnDeviceState.PLAYING -> DeviceMarkState.PLAYING
        OnDeviceState.STARTING -> DeviceMarkState.STARTING
        OnDeviceState.PAUSED -> DeviceMarkState.PAUSED
    }
}

internal class DeviceMarkInputs(
    val reachable: Flow<List<TargetState>>,
    val options: Flow<List<PlayOnOption>>,
    val colours: Flow<Map<String, Long>>,
    val phone: Flow<PhoneNow?>,
    val playedOn: Flow<Map<String, PlayedOn>>,
)

internal fun reachableNow(
    targets: Flow<List<TargetState>>,
    atHome: Flow<Boolean>,
    homeAnswers: Flow<Boolean>,
): Flow<List<TargetState>> = combine(targets, atHome, homeAnswers) { listed, home, answers ->
    PlayOn.reachable(listed, home, answers)
}

internal fun deviceMarksFlow(
    inputs: DeviceMarkInputs,
    compute: (
        Map<String, OnDevice>,
        List<PlayOnOption>,
        Map<String, Long>,
        PhoneNow?,
        Map<String, PlayedOn>,
    ) -> Map<String, DeviceMark> = DeviceMarkRules::marks,
): Flow<Map<String, DeviceMark>> = combine(
    inputs.reachable,
    inputs.options,
    inputs.colours,
    combine(inputs.phone.distinctUntilChanged(), inputs.playedOn) { now, played -> now to played },
) { reachable, options, colours, (now, played) ->
    compute(TargetPlacement.itemsOnDevices(reachable), options, colours, now, played)
}.distinctUntilChanged()

class DeviceMarks(
    targets: TargetsRepository,
    phone: Flow<PhoneNow?>,
    playedOn: Flow<Map<String, PlayedOn>>,
    scope: CoroutineScope,
) {
    val marks: StateFlow<Map<String, DeviceMark>> = deviceMarksFlow(
        DeviceMarkInputs(
            reachable = reachableNow(targets.targets, targets.atHome, targets.homeAnswers),
            options = targets.options,
            colours = targets.colours,
            phone = phone,
            playedOn = playedOn,
        ),
    ).onEach { Diag.log("targets", "dewidebug device marks now ${summary(it)}") }
        .stateIn(scope, SharingStarted.Eagerly, emptyMap())

    private fun summary(marks: Map<String, DeviceMark>): String {
        val byState = marks.values.groupingBy { it.state }.eachCount()
        return DeviceMarkState.entries.joinToString(" ") { "${it.name.lowercase()}=${byState[it] ?: 0}" }
    }
}
