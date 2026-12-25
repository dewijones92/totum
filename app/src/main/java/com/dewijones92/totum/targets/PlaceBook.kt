package com.dewijones92.totum.targets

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
    val untold: Boolean = false,
) {
    fun state(): PlayState = when {
        played -> PlayState.Played
        positionMs == null -> PlayState.Unplayed
        else -> PlayState.InProgress(positionMs, durationMs)
    }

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

    fun sent(asTheyStood: Map<String, NotedPlace>): PlaceBook {
        val all = sentWith - asTheyStood.keys + asTheyStood
        return copy(
            sentWith = all.entries.toList().takeLast(MOST_SENT).associate { it.toPair() },
            resets = resets - asTheyStood.keys,
            others = others.mapValues { (id, other) ->
                if (other.waits && id in asTheyStood) other.copy(beforeItWasSentAgain = true) else other
            },
        )
    }

    fun paused(id: String, place: NotedPlace): PlaceBook =
        copy(sentWith = sentWith.newest(id, place.copy(untold = sentWith[id]?.untold == true), MOST_SENT))

    fun reset(id: String, atMs: Long): PlaceBook = copy(resets = resets.newest(id, atMs, MOST_RESETS))

    fun took(id: String, place: OtherPlace, phone: PhonePlace): PlaceBook {
        val before = sentWith[id]
        val phonesOwn = before?.from == null || !DevicePlaceRule.samePlace(before.state(), phone.state)
        val left = if (phonesOwn) phone.asOther() else others[id]?.takeIf { it.device == null }
        return withOther(id, left).copy(
            sentWith = sentWith.newest(id, NotedPlace.of(place.state(), from = place.device), MOST_SENT),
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

internal fun DevicePlace.asOther(answer: DevicePlacesAnswer, old: Boolean, phoneNowMs: Long) = OtherPlace(
    positionMs = positionMs.coerceAtLeast(0),
    durationMs = durationMs,
    finished = finished,
    device = label,
    atMs = answer.phoneTimeOf(this, phoneNowMs),
    fromBefore = old,
    beforeItWasSentAgain = beforeItWasSentAgain,
)

private fun PhonePlace.asOther(): OtherPlace? = when (val at = state) {
    PlayState.Unplayed -> null
    PlayState.Played -> OtherPlace(positionMs = 0, finished = true, atMs = savedAtMs)
    is PlayState.InProgress -> OtherPlace(at.positionMs, at.durationMs, atMs = savedAtMs)
}
