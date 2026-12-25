package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.data.targets.DevicePlacesAsk
import kotlinx.serialization.Serializable
import java.io.File
import kotlin.math.abs

@Serializable
internal data class HeldDevicePlace(val phoneId: String, val place: DevicePlace)

internal data class PlaceReached(
    val itemId: String,
    val label: String,
    val positionMs: Long,
    val durationMs: Long?,
    val finished: Boolean,
    val start: ItemStart? = null,
)

internal class DevicePlacesKeeper private constructor(
    private val log: EpochLog<HeldDevicePlace>,
    opened: EpochLog.Opened<HeldDevicePlace>,
    private val clock: () -> Long,
) {
    private val epoch = opened.epoch
    private var latest = maxOf(opened.highWater, opened.rows.maxOfOrNull { it.place.seq } ?: 0)
    private val held = LinkedHashMap<Pair<String, String>, HeldDevicePlace>()
    private var lines = opened.rows.size

    init {
        opened.rows.forEach(::hold)
        if (prune() || opened.rewrite) rewrite()
    }

    @Synchronized
    fun reached(phoneId: String, now: PlaceReached) {
        val before = held[phoneId to now.itemId]?.place
        if (!worthWriting(before, now)) return
        val place = DevicePlace(
            seq = ++latest,
            itemId = now.itemId,
            label = now.label,
            positionMs = now.positionMs,
            durationMs = now.durationMs,
            finished = now.finished,
            atMs = clock(),
            beganFromMs = now.start?.beganMs,
            wentOnFromMs = now.start?.wentOnFromMs,
            wentOnAtMs = now.start?.wentOnAtMs,
        )
        write(listOf(HeldDevicePlace(phoneId, place)))
        if (before == null || before.beforeItWasSentAgain || now.finished) {
            Diag.log(
                TAG,
                "dewidebug device places: #${place.seq} ${now.itemId} on ${now.label} is at ${now.positionMs}ms of " +
                    "${now.durationMs}ms finished=${now.finished} for the phone that sent it " +
                    "[before=${before?.positionMs}ms, began at ${place.beganFromMs}ms, went on at " +
                    "${place.wentOnFromMs}ms, holds ${held.size}]",
            )
        }
    }

    private fun worthWriting(before: DevicePlace?, now: PlaceReached): Boolean = when {
        before == null || before.finished || before.beforeItWasSentAgain -> when {
            now.finished -> before?.finished != true || before.beforeItWasSentAgain
            else -> now.positionMs >= WORTH_KEEPING_MS
        }
        now.finished -> true
        else -> abs(before.positionMs - now.positionMs) >= MOVED_MS
    }

    @Synchronized
    fun sentAgain(phoneId: String, itemIds: List<String>) {
        val older = itemIds.mapNotNull { held[phoneId to it] }.filterNot { it.place.beforeItWasSentAgain }
        if (older.isNotEmpty()) write(older.map { it.copy(place = it.place.copy(beforeItWasSentAgain = true)) })
    }

    @Synchronized
    fun answer(ask: DevicePlacesAsk): DevicePlacesAnswer {
        val news = held.values.filter { it.phoneId == ask.phoneId && it.place.seq > ask.after }
        return DevicePlacesAnswer(epoch, latest, clock(), news.map { it.place }.sortedBy { it.seq })
    }

    private fun write(rows: List<HeldDevicePlace>) {
        rows.forEach(::hold)
        lines += rows.size
        if (prune() || lines > MOST_LINES) rewrite() else log.append(rows, orElse = ::rewrite)
    }

    private fun hold(row: HeldDevicePlace) {
        val key = row.phoneId to row.place.itemId
        held.remove(key)
        held[key] = row
    }

    private fun prune(): Boolean {
        val oldest = clock() - OLDEST_MS
        val old = held.filterValues { it.place.atMs < oldest }.keys
        val overTheCap = held.keys.filterNot { it in old }.dropLast(MOST_HELD)
        (old + overTheCap).forEach(held::remove)
        return old.isNotEmpty() || overTheCap.isNotEmpty()
    }

    private fun rewrite() {
        lines = held.size
        log.rewrite(epoch, latest, held.values.toList())
    }

    companion object {
        private const val TAG = "targets"
        private const val MOST_HELD = 500
        private const val MOST_LINES = 3_000
        private const val OLDEST_MS = 30L * 24 * 60 * 60 * 1000
        private const val MOVED_MS = 1_000L
        private const val WORTH_KEEPING_MS = 5_000L

        fun open(file: File, clock: () -> Long = System::currentTimeMillis): DevicePlacesKeeper {
            val log = EpochLog(file, HeldDevicePlace.serializer(), "device places", ownerOnly = true)
            val opened = log.open()
            return DevicePlacesKeeper(log, opened, clock).also {
                Diag.log(
                    TAG,
                    "dewidebug device places: opened ${file.name}: ${it.held.size} place(s), latest #${it.latest} " +
                        "(${opened.how})",
                )
            }
        }
    }
}
