package com.dewijones92.totum.targets

import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.common.Vitals
import com.dewijones92.totum.data.targets.DevicePlaceRule
import com.dewijones92.totum.data.targets.PhonePlace
import com.dewijones92.totum.data.targets.PlaceVerdict
import com.dewijones92.totum.data.targets.TargetAction
import com.dewijones92.totum.data.targets.TargetControl
import com.dewijones92.totum.domain.MediaItemId
import com.dewijones92.totum.domain.PlayState
import com.dewijones92.totum.playback.PlaybackController
import com.dewijones92.totum.playback.QUICK_PAUSE_MS
import com.dewijones92.totum.queue.QueueNotice
import com.dewijones92.totum.queue.ReachedOn
import com.dewijones92.totum.queue.SentTo
import kotlinx.coroutines.CancellationException

fun NotedPlace.deviceAt(positionMs: Long): String? =
    from?.takeIf { DevicePlaceRule.samePlace(state(), PlayState.InProgress(positionMs, durationMs)) }

internal fun PlaceBook.reached(): Map<String, NotedPlace> =
    sentWith.filterValues { it.from != null && it.positionMs != null }

fun PlacesFromDevices.deviceOf(id: String, positionMs: Long): String? = book.sentWith[id]?.deviceAt(positionMs)

fun PlacesFromDevices.reachedOn(id: String, atMs: Long): ReachedOn? = deviceOf(id, atMs)?.let { device ->
    val phones = book.others[id]?.takeIf { it.device == null }?.state() as? PlayState.InProgress
    ReachedOn(id, device, phones?.positionMs?.takeUnless { isAt(it, atMs) })
}

suspend fun PlacesFromDevices.originOf(id: String, atMs: Long): ReachedOn? = quietly(id) {
    reachedOn(id, atMs) ?: book.waitingAhead(id, ofMs = -1)?.takeIf { isAt(it.positionMs, atMs) }?.device?.let {
        ReachedOn(id, it, store.resumePositionMs(MediaItemId(id))?.takeUnless { phones -> isAt(phones, atMs) })
    }
}

suspend fun PlacesFromDevices.playGoesOnFrom(id: String, pausedAtMs: Long): OtherPlace? = quietly(id) {
    book.waitingAhead(id, pausedAtMs)?.let { place ->
        val savedAtMs = store.lastSavedAtEpochMs(MediaItemId(id))
        val justPaused = savedAtMs != null && clock() - savedAtMs in 0 until QUICK_PAUSE_MS
        val phone = PhonePlace(PlayState.InProgress(pausedAtMs, place.durationMs), savedAtMs)
        val staysHere = justPaused || movedWhilePaused(id, pausedAtMs)
        place.takeIf { !staysHere && judge(id, place, phone) is PlaceVerdict.Take }
    }
}

class BackToThePhonesPlace(
    private val places: PlacesFromDevices,
    private val controller: PlaybackController,
    private val targets: TargetsRepository,
) {
    suspend fun go(notice: QueueNotice.CarriedOn) {
        val from = notice.from ?: return
        val to = from.insteadMs ?: return
        val on = from.playsOn
        val went = if (on == null) hereTo(to, from.itemId, notice.positionMs) else thereTo(to, from.itemId, on)
        Diag.log(
            "targets",
            "dewidebug device-place: ${from.itemId} asked back to the phone's ${to}ms from ${notice.positionMs}ms on " +
                "${on?.label ?: "this phone"}: ${if (went) "went" else "it plays something else now"}",
        )
    }

    private suspend fun hereTo(toMs: Long, id: String, leftMs: Long): Boolean {
        val now = controller.state.value?.takeIf { it.itemId.value == id } ?: return false
        controller.seekTo(toMs)
        places.leftFor(id, leftMs, now.durationMs)
        return true
    }

    private fun thereTo(toMs: Long, id: String, on: SentTo): Boolean {
        val state = targets.targets.value.firstOrNull { it.target.id == on.id }
        if (state?.current?.item?.itemId != id) return false
        targets.act(on.id, TargetControl(TargetAction.SEEK, positionMs = toMs))
        return true
    }
}

private fun isAt(positionMs: Long, atMs: Long) =
    DevicePlaceRule.samePlace(PlayState.InProgress(positionMs, null), PlayState.InProgress(atMs, null))

private suspend fun <T> quietly(id: String, look: suspend () -> T?): T? = try {
    look()
} catch (e: CancellationException) {
    throw e
} catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
    Vitals.add("devicePlaces.failed", 1)
    Diag.warn("targets", "dewidebug device-place: $id is shown without where its place came from", e)
    null
}
