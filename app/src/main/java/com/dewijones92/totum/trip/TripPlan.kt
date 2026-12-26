package com.dewijones92.totum.trip

import com.dewijones92.totum.common.DeviceWord
import com.dewijones92.totum.data.queue.QueueEntry
import com.dewijones92.totum.data.queue.QueueSnapshot
import com.dewijones92.totum.domain.BYTES_PER_GB
import com.dewijones92.totum.domain.DownloadState
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayHandle
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.formatBytes
import com.dewijones92.totum.domain.isPermanent
import com.dewijones92.totum.downloads.home.aheadFor

const val UNGROUPED = "trip:ungrouped"

data class PiFile(val id: MediaItemId, val title: String, val bytes: Long)

data class TripInputs(
    val queue: QueueSnapshot,
    val perGroup: Int,
    val states: Map<MediaItemId, DownloadState>,
    val attempts: Map<MediaItemId, Int>,
    val piFiles: List<PiFile>,
    val freeBytes: Long?,
    val finished: (PlayableItem) -> Boolean,
    val fetchesAudioOnly: (PlayableItem) -> Boolean,
    val atHome: (PlayableItem) -> Boolean,
    val cancelled: Set<MediaItemId> = emptySet(),
    val maxAttempts: Int = MAX_ATTEMPTS,
    val reserveBytes: Long = RESERVE_BYTES,
)

data class Skipped(val item: PlayableItem, val why: String)

data class TripPlan(
    val wanted: List<PlayableItem>,
    val onPhone: Int,
    val fetching: Int,
    val fetch: List<PlayableItem>,
    val copyFromPi: List<MediaItemId>,
    val piExtras: List<PiFile>,
    val skipped: List<Skipped>,
    val failed: Int,
    val lowSpace: Boolean,
)

fun planTrip(inputs: TripInputs): TripPlan {
    val groups = inputs.queue.entries.map(::groupKey).distinct()
    val keep = groups.associateWith { inputs.perGroup }
    val wanted = aheadFor(inputs.queue, keep, { false }, inputs.finished, ::groupKey)
    val missing = wanted.filter { inputs.states[it.item.id].let { s -> s !is DownloadState.Downloaded } }
    val onPhone = wanted.size - missing.size
    val fetching = missing.count { inputs.states[it.item.id] is DownloadState.Downloading }
    val idle = missing.filter { inputs.states[it.item.id] !is DownloadState.Downloading }

    val lowSpace = inputs.freeBytes?.let { it < inputs.reserveBytes } == true
    val room = Room(inputs.freeBytes?.takeUnless { lowSpace }?.let { it - inputs.reserveBytes - stillToCome(inputs) })
    val sorted = Sorted(inputs, room)
    idle.forEach(sorted::place)

    val queuedIds = wanted.map { it.item.id }.toSet()
    val extras = if (lowSpace) emptyList() else piExtras(inputs, queuedIds, room)
    return TripPlan(
        wanted = wanted,
        onPhone = onPhone,
        fetching = fetching,
        fetch = if (lowSpace) emptyList() else sorted.fetch.toList(),
        copyFromPi = if (lowSpace) emptyList() else sorted.copy.toList(),
        piExtras = extras,
        skipped = sorted.skipped.toList(),
        failed = sorted.failed,
        lowSpace = lowSpace,
    )
}

private fun stillToCome(inputs: TripInputs): Long {
    val atHome = inputs.piFiles.associate { it.id to it.bytes }
    return inputs.states.entries.sumOf { (id, state) ->
        val coming = state as? DownloadState.Downloading ?: return@sumOf 0L
        val whole = coming.totalBytes ?: atHome[id] ?: return@sumOf 0L
        (whole - coming.downloadedBytes).coerceAtLeast(0L)
    }
}

private class Sorted(private val inputs: TripInputs, private val room: Room) {
    val fetch = mutableListOf<PlayableItem>()
    val copy = mutableListOf<MediaItemId>()
    val skipped = mutableListOf<Skipped>()
    var failed = 0
        private set

    fun place(item: PlayableItem) {
        val state = inputs.states[item.item.id]
        val why = skipReason(item, state, inputs)
        when {
            why != null -> {
                skipped += Skipped(item, why)
                if (state is DownloadState.Failed) failed++
            }
            inputs.atHome(item) -> copyIfThereIsRoom(item)
            else -> fetch += item
        }
    }

    private fun copyIfThereIsRoom(item: PlayableItem) {
        val tooBig = room.reserve(inputs.piFiles.firstOrNull { it.id == item.item.id }?.bytes)
        if (tooBig == null) copy += item.item.id else skipped += Skipped(item, tooBig)
    }
}

private fun skipReason(item: PlayableItem, state: DownloadState?, inputs: TripInputs): String? = when {
    item.handle is PlayHandle.LocalVideo -> "it is already a file on ${DeviceWord.thisDevice}"
    inputs.atHome(item) -> givenUpReason(item.item.id, state, inputs)
    !inputs.fetchesAudioOnly(item) -> "a film or a torrent is a download you ask for, never one the trip starts"
    item.fetchUrl == null -> "it has nothing to fetch yet"
    else -> givenUpReason(item.item.id, state, inputs)
}

private fun givenUpReason(id: MediaItemId, state: DownloadState?, inputs: TripInputs): String? = when {
    id in inputs.cancelled -> "you cancelled its download, so the trip leaves it; Copy now still copies it"
    state is DownloadState.Failed && state.isPermanent -> "asking again cannot help: ${state.reason.take(REASON_CHARS)}"
    state is DownloadState.Failed && (inputs.attempts[id] ?: 0) >= inputs.maxAttempts ->
        "gave up after ${inputs.attempts[id]} attempts"
    else -> null
}

private fun piExtras(inputs: TripInputs, queued: Set<MediaItemId>, room: Room): List<PiFile> = inputs.piFiles.filter {
    val state = inputs.states[it.id]
    it.id !in queued && !onPhoneOrComing(state) && givenUpReason(it.id, state, inputs) == null &&
        room.reserve(it.bytes) == null
}

private class Room(private var left: Long?) {
    fun reserve(bytes: Long?): String? {
        val has = left ?: return null
        val needs = bytes ?: return null
        if (needs > has) {
            return "it needs ${formatBytes(needs)} and there is room for ${formatBytes(has.coerceAtLeast(0L))}"
        }
        left = has - needs
        return null
    }
}

private fun onPhoneOrComing(state: DownloadState?): Boolean =
    state is DownloadState.Downloaded || state is DownloadState.Downloading

private fun groupKey(entry: QueueEntry): String = entry.group?.id ?: UNGROUPED

const val MAX_ATTEMPTS = 2
const val RESERVE_BYTES = 2 * BYTES_PER_GB
private const val REASON_CHARS = 100
