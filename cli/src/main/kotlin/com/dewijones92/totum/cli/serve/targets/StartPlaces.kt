package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.CarriedOn
import com.dewijones92.totum.domain.isNearlyFinished
import kotlinx.serialization.Serializable

@Serializable
internal data class StartPlace(
    val itemId: String,
    val sentMs: Long? = null,
    val sentBy: String? = null,
    val nextMs: Long? = null,
    val own: Boolean = false,
    val beganMs: Long? = null,
) {
    fun carriedOnFrom(ms: Long, askedByThePhone: Boolean): CarriedOn? = when {
        ms <= 0 -> null
        askedByThePhone && sentMs == ms -> CarriedOn(itemId, ms, sentBy)
        nextMs == ms -> CarriedOn(itemId, ms, sentBy.takeUnless { own })
        else -> null
    }
}

internal sealed interface StartAsk {
    val exactMs: Long?

    data class ByThePhone(override val exactMs: Long?) : StartAsk
    data object ItsPlace : StartAsk {
        override val exactMs: Long? = null
    }
    data class GoesOn(override val exactMs: Long) : StartAsk
    data class SameAgain(override val exactMs: Long) : StartAsk

    fun forTheNextItem(): StartAsk = if (this is ByThePhone && exactMs == null) this else ItsPlace
}

internal class SentPlaces(
    val itemIds: List<String>,
    val places: Map<String, Long>?,
    val by: String?,
    val goesOnWith: String?,
)

internal class ItemStart(val beganMs: Long?, val wentOnFromMs: Long?, val wentOnAtMs: Long?)

internal class StartPlaces(private val label: String, private val clock: () -> Long) {
    private class WentOnHere(val itemId: String, val fromMs: Long, val atMs: Long)

    @Volatile
    private var places = emptyMap<String, StartPlace>()

    @Volatile
    private var carried: CarriedOn? = null

    @Volatile
    private var wentOn: WentOnHere? = null

    @Volatile
    var onItem: String? = null
        private set

    fun nextOf(itemId: String): Long? = places[itemId]?.nextMs

    fun carriedOn(itemId: String?): CarriedOn? = carried?.takeIf { it.itemId == itemId }

    fun startOf(itemId: String): ItemStart {
        val last = wentOn?.takeIf { it.itemId == itemId }
        return ItemStart(places[itemId]?.beganMs, last?.fromMs, last?.atMs)
    }

    fun startsAt(queued: () -> Set<String>, current: String?): Map<String, Long> {
        val held = places.values.filter { it.nextMs != null && it.itemId != current }
        if (held.isEmpty()) return emptyMap()
        val ids = queued()
        return held.filter { it.itemId in ids }.associate { it.itemId to checkNotNull(it.nextMs) }
    }

    @Synchronized
    fun keepOnly(itemIds: Set<String>) {
        if (places.keys.any { it !in itemIds }) places = places.filterKeys { it in itemIds }
    }

    @Synchronized
    fun sent(now: SentPlaces): Map<String, Long?> {
        val overruled = HashMap<String, Long?>()
        val next = LinkedHashMap(places)
        now.itemIds.forEach { id ->
            val was = places[id]
            val began = if (id == now.goesOnWith) 0L else null
            val said = now.places?.get(id)?.takeIf { it >= WORTH_KEEPING_MS }
            val asLastTime = said != null && said == was?.sentMs
            val stays = now.places == null || asLastTime && was?.own == true
            if (now.places != null && said != was?.sentMs) overruled[id] = said
            next[id] = if (stays) {
                (was ?: StartPlace(id)).let { it.copy(sentBy = if (asLastTime) now.by else it.sentBy, beganMs = began) }
            } else {
                StartPlace(id, sentMs = said, sentBy = now.by.takeIf { said != null }, nextMs = said, beganMs = began)
            }
        }
        places = next.filterValues { it != StartPlace(it.itemId) }
        Diag.log(
            TAG,
            "dewidebug $label: ${now.itemIds.size} item(s) came with ${now.places?.size ?: "no word on"} place(s) " +
                "[${now.itemIds.count { nextOf(it) != null }} of them start at one, " +
                "${now.itemIds.count { places[it]?.own == true }} where the device left them, " +
                "goes on with ${now.goesOnWith}]",
        )
        return overruled
    }

    @Synchronized
    fun left(itemId: String, placeMs: Long, lengthMs: Long?, finished: Boolean) {
        val gone = finished || placeMs < WORTH_KEEPING_MS || isNearlyFinished(placeMs, lengthMs ?: 0)
        holds(itemId, placeMs.takeUnless { gone })
    }

    @Synchronized
    fun sought(itemId: String, toMs: Long, lengthMs: Long?) {
        carriedOn(itemId)?.let { if (toMs < it.fromMs) carried = null }
        left(itemId, toMs, lengthMs, finished = false)
    }

    @Synchronized
    fun holds(itemId: String, nextMs: Long?) {
        val was = places[itemId]
        if (was?.nextMs == nextMs) return
        places = places + (itemId to (was ?: StartPlace(itemId)).copy(nextMs = nextMs, own = nextMs != null))
    }

    @Synchronized
    fun started(itemId: String, fromMs: Long, ask: StartAsk) {
        if (ask is StartAsk.SameAgain && wentOn?.itemId == itemId) return
        val was = places[itemId]
        val held = was?.takeIf { fromMs > 0 && it.nextMs == fromMs }
        val goesOn = ask is StartAsk.GoesOn
        if (!goesOn || was?.beganMs == null) {
            carried = was?.carriedOnFrom(fromMs, askedByThePhone = ask is StartAsk.ByThePhone)
        }
        val began = was?.beganMs ?: fromMs.takeIf { !goesOn || held != null }
        places = places + (itemId to (was ?: StartPlace(itemId)).copy(beganMs = began))
        wentOn(itemId, fromMs)
        Diag.log(
            TAG,
            "dewidebug $label: $itemId ${if (goesOn) "goes on" else "begins"} at ${fromMs}ms " +
                "[sent=${was?.sentMs}ms held=${was?.nextMs}ms own=${was?.own} firstBegan=${began}ms " +
                "carriedOn=${carried != null}]",
        )
    }

    @Synchronized
    fun wentOn(itemId: String, fromMs: Long) {
        wentOn = WentOnHere(itemId, fromMs, clock())
        onItem = itemId
    }

    @Synchronized
    fun refused(askedMs: Long, receiverMs: Long) {
        val last = wentOn?.takeIf { it.fromMs == askedMs } ?: return
        wentOn = WentOnHere(last.itemId, receiverMs, last.atMs)
        carried = null
        places[last.itemId]?.let { places = places + (last.itemId to it.copy(beganMs = 0)) }
        Diag.warn(
            TAG,
            "dewidebug $label: ${last.itemId} was to begin at ${askedMs}ms, but the device never went there and is " +
                "at ${receiverMs}ms, so it counts as begun at its start",
        )
    }

    fun saved(queued: Set<String>): List<StartPlace> = places.values.filter { it.itemId in queued }

    @Synchronized
    fun restore(saved: List<StartPlace>, current: String?) {
        places = saved.associateBy { it.itemId }
        onItem = current?.takeIf { places[it]?.beganMs != null }
        if (saved.isNotEmpty()) {
            Diag.log(TAG, "dewidebug $label: ${saved.count { it.nextMs != null }} place(s) to start at are back")
        }
    }

    private companion object {
        const val TAG = "targets"
        const val WORTH_KEEPING_MS = 5_000L
    }
}
