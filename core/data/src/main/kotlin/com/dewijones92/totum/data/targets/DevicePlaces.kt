package com.dewijones92.totum.data.targets

import com.dewijones92.totum.domain.PlayState
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlin.math.abs

public const val PHONE_ID_HEADER: String = "X-Totum-Phone"

@OptIn(ExperimentalSerializationApi::class)
@Serializable
public data class DevicePlace(
    val seq: Long,
    val itemId: String,
    val label: String,
    val positionMs: Long,
    val durationMs: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val finished: Boolean = false,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val beforeItWasSentAgain: Boolean = false,
    val atMs: Long,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val beganFromMs: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val wentOnFromMs: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val wentOnAtMs: Long? = null,
)

@Serializable
public data class DevicePlacesAnswer(
    val epoch: String,
    val latest: Long,
    val nowMs: Long,
    val places: List<DevicePlace> = emptyList(),
)

public data class DevicePlacesAsk(val phoneId: String, val after: Long)

public fun DevicePlacesAnswer.phoneTimeOf(place: DevicePlace, phoneNowMs: Long): Long? =
    phoneTimeOf(place.atMs, phoneNowMs)

public fun DevicePlacesAnswer.phoneTimeOf(piTimeMs: Long, phoneNowMs: Long): Long? {
    val ageMs = nowMs - piTimeMs
    return if (ageMs in 0..OLDEST_BELIEVED_MS) phoneNowMs - ageMs else null
}

public data class PhonePlace(val state: PlayState, val savedAtMs: Long?)

@Serializable
public enum class Begun { TOLD, CHOSEN, LATER }

public class SentNote(public val state: PlayState, public val movedBefore: Boolean?)

public class WentOn(public val fromMs: Long, public val atMs: Long?)

public class PlaceQuestion(
    public val device: PlayState,
    public val deviceAtMs: Long?,
    public val phone: PhonePlace,
    public val sent: SentNote?,
    public val resetAtMs: Long?,
    public val nowMs: Long,
    public val begun: Begun = Begun.LATER,
    public val waiting: PlayState? = null,
    public val inThePlayer: Boolean = false,
    public val fromBefore: Boolean = false,
    public val beforeItWasSentAgain: Boolean = false,
    public val wentOn: WentOn? = null,
)

public sealed interface PlaceVerdict {
    public val because: String

    public data class Take(override val because: String) : PlaceVerdict
    public data class Keep(override val because: String) : PlaceVerdict
    public data class Wait(override val because: String) : PlaceVerdict
    public data class Same(override val because: String) : PlaceVerdict
    public data class StartedOver(override val because: String) : PlaceVerdict
}

public object DevicePlaceRule {

    public fun decide(q: PlaceQuestion): PlaceVerdict = when {
        samePlace(q.phone.state, q.device) -> PlaceVerdict.Same("both are at the same place")
        q.fromBefore -> PlaceVerdict.Keep("the device was there before this phone first asked")
        startedOver(q, q.phone.state) ->
            PlaceVerdict.StartedOver("the device began it at its start, and is not past the phone's place")
        startedOver(q, q.waiting ?: PlayState.Unplayed) ->
            PlaceVerdict.StartedOver("the device began it at its start, and is not past the place that waits")
        wentOnFromAPlaceThePhoneHadPassed(q) ->
            PlaceVerdict.Keep("the phone had passed the place the device went on from, and the device is behind it")
        q.inThePlayer -> PlaceVerdict.Wait("the phone has it in its player")
        !phoneMoved(q) && q.resetAtMs == null -> PlaceVerdict.Take("only the device moved since it was sent")
        else -> theNewer(q)
    }

    private fun theNewer(q: PlaceQuestion): PlaceVerdict {
        val phoneAtMs = listOfNotNull(q.phone.savedAtMs.takeIf { phoneMoved(q) }, q.resetAtMs).maxOrNull()
        return when {
            q.deviceAtMs == null -> PlaceVerdict.Keep("both moved, and the Pi's clock does not say when")
            phoneAtMs == null || phoneAtMs > q.nowMs ->
                PlaceVerdict.Keep("both moved, and the phone's clock does not say when")
            q.deviceAtMs > phoneAtMs -> PlaceVerdict.Take("both moved, the device last")
            else -> PlaceVerdict.Keep("both moved, the phone last")
        }
    }

    private fun phoneMoved(q: PlaceQuestion): Boolean {
        val sent = q.sent ?: return true
        val movedSinceTheRow = q.beforeItWasSentAgain && sent.movedBefore != false
        return movedSinceTheRow || !samePlace(q.phone.state, sent.state)
    }

    private fun wentOnFromAPlaceThePhoneHadPassed(q: PlaceQuestion): Boolean =
        phoneMoved(q) && isBehind(q.device, q.phone.state) && isPast(q.phone.state, q.sent?.state) &&
            wentOnFromAnOldPlace(q)

    private fun isPast(phone: PlayState, sent: PlayState?): Boolean =
        sent == null || sent == PlayState.Unplayed || isBehind(sent, phone)

    private fun wentOnFromAnOldPlace(q: PlaceQuestion): Boolean {
        val wentOn = q.wentOn ?: return true
        val wasBehind = isBehind(PlayState.InProgress(wentOn.fromMs, null), q.phone.state)
        val phoneAtMs = q.phone.savedAtMs
        return wasBehind && (phoneAtMs == null || wentOn.atMs == null || phoneAtMs <= wentOn.atMs)
    }

    private fun startedOver(q: PlaceQuestion, there: PlayState): Boolean = when (q.begun) {
        Begun.TOLD -> false
        Begun.CHOSEN -> there is PlayState.InProgress && isBehind(q.device, there)
        Begun.LATER -> isBehind(q.device, there)
    }

    public fun isBehind(device: PlayState, there: PlayState): Boolean = device is PlayState.InProgress &&
        (there == PlayState.Played || there is PlayState.InProgress && device.positionMs < there.positionMs)

    public fun samePlace(a: PlayState, b: PlayState): Boolean = when (a) {
        PlayState.Unplayed -> b == PlayState.Unplayed
        PlayState.Played -> b == PlayState.Played
        is PlayState.InProgress -> b is PlayState.InProgress && abs(a.positionMs - b.positionMs) < CLOSE_ENOUGH_MS
    }

    private const val CLOSE_ENOUGH_MS = 5_000L
}

private const val OLDEST_BELIEVED_MS = 31L * 24 * 60 * 60 * 1000
