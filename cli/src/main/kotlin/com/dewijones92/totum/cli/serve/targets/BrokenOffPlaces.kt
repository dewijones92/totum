package com.dewijones92.totum.cli.serve.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.MediaKind
import com.dewijones92.totum.domain.PlayableItem
import com.dewijones92.totum.domain.isNearlyFinished
import kotlinx.serialization.Serializable
import kotlin.math.abs

@Serializable
internal data class BrokenOffPlace(
    val itemId: String,
    val placeMs: Long,
    val askedMs: Long? = null,
    val silentTries: Int = 0,
)

internal class SoundBreak(
    val item: PlayableItem,
    val placeMs: Long,
    val lengthMs: Long?,
    val live: Boolean,
    val heard: Boolean,
    val unreachable: Boolean,
)

internal class BrokenOffPlaces(private val label: String) {
    private class Asked(val itemId: String, val ms: Long?)
    private class Playing(val itemId: String, val askedMs: Long?, val tried: BrokenOffPlace?)

    @Volatile
    private var places = emptyList<BrokenOffPlace>()
    private var asked: Asked? = null
    private var playing: Playing? = null

    fun saved(): List<BrokenOffPlace> = places

    fun restore(saved: List<BrokenOffPlace>) {
        saved.filter { it.placeMs > 0 }.forEach(::keep)
        if (saved.isNotEmpty()) {
            Diag.log(TAG, "dewidebug $label: ${places.size} place(s) where a sound broke off are held from before")
        }
    }

    fun placeOf(itemId: String): Long? = heldFor(itemId)?.placeMs

    private fun heldFor(itemId: String): BrokenOffPlace? = places.find { it.itemId == itemId }

    private fun forget(itemId: String) {
        places = places.filter { it.itemId != itemId }
    }

    fun askedByThePhone(itemId: String, askedMs: Long?): Long? {
        asked = Asked(itemId, askedMs)
        val held = heldFor(itemId) ?: return askedMs
        val fromTheStart = askedMs == 0L
        val theBreakWins = !fromTheStart && (askedMs ?: 0) == (held.askedMs ?: 0)
        val why = when {
            theBreakWins -> "where it broke off wins, the phone asked for the same as last time"
            fromTheStart -> "the phone wins, it asked for the beginning"
            else -> "the phone wins, it asked for something else than last time"
        }
        Diag.log(
            TAG,
            "dewidebug $label: $itemId was sent again: $why [brokeOffAt=${held.placeMs}ms " +
                "askedNow=${askedMs.orNoPlace()} askedLastTime=${held.askedMs.orNoPlace()}]",
        )
        if (theBreakWins) return held.placeMs
        forget(itemId)
        return askedMs
    }

    fun overruled(by: Map<String, Long?>) {
        val gone = places.filter { it.itemId in by && (by[it.itemId] == null || by[it.itemId] != it.askedMs) }
        if (gone.isEmpty()) return
        places = places - gone.toSet()
        Diag.log(
            TAG,
            "dewidebug $label: the phone sent another place, 0, or none any more, for ${gone.map { it.itemId }}, so " +
                "they no longer start where they broke off",
        )
    }

    fun sought(itemId: String, toMs: Long) {
        val held = heldFor(itemId) ?: return
        forget(itemId)
        Diag.log(
            TAG,
            "dewidebug $label: $itemId was sought to ${toMs}ms, so it no longer starts where it broke off, " +
                "at ${held.placeMs}ms",
        )
    }

    fun started(itemId: String, fromMs: Long) {
        val held = heldFor(itemId)
        forget(itemId)
        val before = playing?.takeIf { it.itemId == itemId }
        val askedNow = asked?.takeIf { it.itemId == itemId }
        asked = null
        playing = Playing(
            itemId,
            askedMs = if (askedNow != null) askedNow.ms else held?.askedMs ?: before?.askedMs,
            tried = held?.takeIf { it.placeMs == fromMs },
        )
    }

    fun brokeOff(broken: SoundBreak) {
        val itemId = broken.item.item.id.value
        val was = playing?.takeIf { it.itemId == itemId }
        val tried = was?.tried?.takeIf { abs(broken.placeMs - it.placeMs) < WORTH_KEEPING_MS }
        val silentTries = when {
            tried == null -> 0
            broken.unreachable -> tried.silentTries
            else -> tried.silentTries + 1
        }
        val whyNot = whyNotKept(broken) ?: whyNotTriedAgain(broken, tried, silentTries)
        Diag.log(
            TAG,
            "dewidebug $label: $itemId broke off at ${broken.placeMs}ms, " +
                (whyNot?.let { "the place is not kept: $it" } ?: "the place is kept for its next start") +
                " [length=${broken.lengthMs}ms kind=${broken.item.item.contentKind} pillar=${broken.item.pillar} " +
                "asked=${was?.askedMs.orNoPlace()} startedWhereItBrokeOff=${was?.tried != null} " +
                "heard=${broken.heard} unreachable=${broken.unreachable} silentTries=$silentTries held=${places.size}]",
        )
        if (whyNot == null) keep(BrokenOffPlace(itemId, broken.placeMs, was?.askedMs, silentTries))
    }

    private fun whyNotKept(broken: SoundBreak): String? = when {
        broken.live -> "it is live"
        broken.item.item.contentKind == MediaContentKind.MUSIC -> "it is music"
        broken.placeMs < WORTH_KEEPING_MS -> "it had hardly begun"
        broken.lengthMs == null -> null
        isNearlyFinished(broken.placeMs, broken.lengthMs) -> "it was nearly at its end"
        broken.heard && broken.item.pillar == MediaKind.VIDEO && broken.lengthMs < SHORT_VIDEO_MS ->
            "it is a video shorter than ten minutes, so it may be a song"
        else -> null
    }

    private fun whyNotTriedAgain(broken: SoundBreak, tried: BrokenOffPlace?, silentTries: Int): String? = when {
        tried == null -> null
        broken.heard && !broken.unreachable -> "it was started from there already and got no further"
        silentTries >= MOST_SILENT_TRIES -> "it was started from there $silentTries times and nothing was heard"
        else -> null
    }

    private fun keep(place: BrokenOffPlace) {
        places = (places.filter { it.itemId != place.itemId } + place).takeLast(MOST_KEPT)
    }

    private fun Long?.orNoPlace(): String = this?.let { "${it}ms" } ?: "no place"

    private companion object {
        const val MOST_KEPT = 50
        const val TAG = "targets"
        const val MOST_SILENT_TRIES = 5
        const val WORTH_KEEPING_MS = 5_000L
        const val SHORT_VIDEO_MS = 600_000L
    }
}
