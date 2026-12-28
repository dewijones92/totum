package com.dewijones92.totum.targets

import com.dewijones92.totum.data.targets.Begun
import com.dewijones92.totum.data.targets.DevicePlace
import com.dewijones92.totum.data.targets.DevicePlaceRule
import com.dewijones92.totum.data.targets.DevicePlacesAnswer
import com.dewijones92.totum.data.targets.PhonePlace
import com.dewijones92.totum.data.targets.phoneTimeOf
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.domain.isNearlyFinished
import kotlinx.serialization.Serializable

@Serializable
data class NotedPlace(
    val positionMs: Long? = null,
    val durationMs: Long? = null,
    val played: Boolean = false,
    val from: String? = null,
    val begun: Begun = Begun.LATER,
    val movedBefore: Boolean? = null,
) {
    fun state(): PlayState = when {
        played -> PlayState.Played
        positionMs == null -> PlayState.Unplayed
        else -> PlayState.InProgress(positionMs, durationMs)
    }

    fun after(before: NotedPlace?): NotedPlace =
        copy(movedBefore = before?.let { it.movedBefore == true || !isWhere(it) })

    fun insteadOf(sent: NotedPlace?): NotedPlace = copy(
        begun = sent?.begun ?: Begun.LATER,
        movedBefore = if (sent == null || isWhere(sent)) sent?.movedBefore else true,
    )

    fun isWorthMost(): Boolean = positionMs != null || begun != Begun.LATER

    private fun isWhere(other: NotedPlace) = DevicePlaceRule.samePlace(other.state(), state())

    companion object {
        fun of(state: PlayState, from: String? = null): NotedPlace = when (state) {
            PlayState.Unplayed -> NotedPlace(from = from)
            PlayState.Played -> NotedPlace(played = true, from = from)
            is PlayState.InProgress -> NotedPlace(state.positionMs, state.durationMs, from = from)
        }

        fun whereItPaused(positionMs: Long, durationMs: Long?): NotedPlace? = when {
            isNearlyFinished(positionMs, durationMs ?: 0) -> NotedPlace(played = true)
            positionMs < SOONEST_SAVED_MS -> null
            else -> NotedPlace(positionMs, durationMs)
        }

        private const val SOONEST_SAVED_MS = 5_000L
    }
}

@Serializable
data class OtherPlace(
    val positionMs: Long,
    val durationMs: Long? = null,
    val finished: Boolean = false,
    val device: String? = null,
    val atMs: Long? = null,
    val waits: Boolean = false,
    val fromBefore: Boolean = false,
    val beforeItWasSentAgain: Boolean = false,
    val begun: Begun = Begun.LATER,
    val wentOnFromMs: Long? = null,
    val wentOnAtMs: Long? = null,
) {
    fun state(): PlayState = if (finished || isNearlyFinished(positionMs, durationMs ?: 0)) {
        PlayState.Played
    } else {
        PlayState.InProgress(positionMs, durationMs)
    }
}

@Serializable
data class PlaceBook(
    val epoch: String? = null,
    val seq: Long = 0,
    val readingOld: Boolean = true,
    val cameAtMs: Long? = null,
    val sentWith: Map<String, NotedPlace> = emptyMap(),
    val resets: Map<String, Long> = emptyMap(),
    val others: Map<String, OtherPlace> = emptyMap(),
) {
    fun waitingAhead(id: String, ofMs: Long): OtherPlace? =
        others[id]?.takeIf { it.waits && it.state() is PlayState.InProgress && it.positionMs > ofMs }

    fun withOther(id: String, other: OtherPlace?): PlaceBook =
        copy(others = if (other == null) others - id else others.newest(id, other, MOST_OTHERS))

    fun sent(asTheyStood: Map<String, NotedPlace>, answered: Boolean = true): PlaceBook {
        val notes = asTheyStood.mapValues { (id, note) -> note.after(sentWith[id]) }
        val (halfHeardOrStarted, unplayed) = notes.entries.partition { it.value.isWorthMost() }
        val all = (sentWith - asTheyStood.keys).entries.toList() + unplayed + halfHeardOrStarted
        return copy(
            sentWith = all.takeLast(MOST_SENT).associate { it.toPair() },
            resets = if (answered) resets - asTheyStood.keys else resets,
            others = others.mapValues { (id, other) ->
                if (id in asTheyStood) other.copy(beforeItWasSentAgain = true) else other
            },
        )
    }

    fun paused(id: String, place: NotedPlace): PlaceBook =
        copy(sentWith = sentWith.newest(id, place.insteadOf(sentWith[id]), MOST_SENT))

    fun begunOf(row: DevicePlace): Begun {
        if (row.beforeItWasSentAgain) return Begun.LATER
        val note = sentWith[row.itemId]
        val beganFromMs = row.beganFromMs
        return when {
            beganFromMs != null && beganFromMs > 0 -> Begun.TOLD
            note == null -> Begun.LATER
            beganFromMs != null && note.begun == Begun.TOLD && note.from == null -> Begun.LATER
            else -> note.begun
        }
    }

    fun startedOver(id: String, place: OtherPlace): PlaceBook = if (isBehindTheOther(id, place)) {
        this
    } else {
        withOther(id, place.copy(waits = false))
    }

    fun same(id: String, place: OtherPlace): PlaceBook {
        val other = others[id] ?: return this
        return when {
            DevicePlaceRule.samePlace(other.state(), place.state()) -> withOther(id, null)
            place.begun != Begun.TOLD && isBehindTheOther(id, place) -> this
            else -> withOther(id, other.copy(waits = false))
        }
    }

    /** Finished, or marked as not played, since it was last sent. [now] is this phone's own state, as in the note. */
    fun startsOver(id: String, now: PlayState?): Boolean =
        id in resets || now.isAtItsEnd() && sentWith[id]?.state()?.isAtItsEnd() == false

    fun waitingSinceBeforeTheSend(id: String): OtherPlace? =
        others[id]?.takeIf { it.waits && it.beforeItWasSentAgain }

    private fun isBehindTheOther(id: String, place: OtherPlace) = others[id]
        ?.takeIf { it.device == null || it.beforeItWasSentAgain }
        ?.let { DevicePlaceRule.isBehind(place.state(), it.state()) } == true

    fun reset(id: String, atMs: Long): PlaceBook = copy(
        resets = resets.newest(id, atMs, MOST_RESETS),
        others = others - id,
    )

    fun took(id: String, place: OtherPlace, phone: PhonePlace): PlaceBook {
        val before = sentWith[id]
        val phonesOwn = before?.from == null || !DevicePlaceRule.samePlace(before.state(), phone.state)
        val left = if (phonesOwn) phone.asOther() else others[id]?.takeIf { it.device == null }
        val sent = NotedPlace.of(place.state(), from = place.device).copy(begun = Begun.TOLD, movedBefore = false)
        return withOther(id, left).copy(
            sentWith = sentWith.newest(id, sent, MOST_SENT),
            resets = resets - id,
        )
    }

    private fun <T> Map<String, T>.newest(id: String, value: T, most: Int): Map<String, T> =
        (this - id).entries.toList().takeLast(most - 1).associate { it.toPair() } + (id to value)

    companion object {
        private const val MOST_SENT = 500
        private const val MOST_RESETS = 200
        private const val MOST_OTHERS = 200
    }
}

internal fun DevicePlace.asOther(answer: DevicePlacesAnswer, book: PlaceBook, phoneNowMs: Long) = OtherPlace(
    positionMs = positionMs.coerceAtLeast(0),
    durationMs = durationMs,
    finished = finished,
    device = label,
    atMs = answer.phoneTimeOf(this, phoneNowMs),
    fromBefore = book.readingOld,
    beforeItWasSentAgain = beforeItWasSentAgain,
    begun = book.begunOf(this),
    wentOnFromMs = wentOnFromMs,
    wentOnAtMs = wentOnAtMs?.let { answer.phoneTimeOf(it, phoneNowMs) },
)

private fun PhonePlace.asOther(): OtherPlace? = when (val at = state) {
    PlayState.Unplayed -> null
    PlayState.Played -> OtherPlace(positionMs = 0, finished = true, atMs = savedAtMs)
    is PlayState.InProgress -> OtherPlace(at.positionMs, at.durationMs, atMs = savedAtMs)
}
