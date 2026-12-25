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
)

@Serializable
public data class DevicePlacesAnswer(
    val epoch: String,
    val latest: Long,
    val nowMs: Long,
    val places: List<DevicePlace> = emptyList(),
)

public data class DevicePlacesAsk(val phoneId: String, val after: Long)

public fun DevicePlacesAnswer.phoneTimeOf(place: DevicePlace, phoneNowMs: Long): Long? {
    val ageMs = nowMs - place.atMs
    return if (ageMs in 0..OLDEST_BELIEVED_MS) phoneNowMs - ageMs else null
}

public data class PhonePlace(val state: PlayState, val savedAtMs: Long?)

public class PlaceQuestion(
    public val device: PlayState,
    public val deviceAtMs: Long?,
    public val phone: PhonePlace,
    public val sentWith: PlayState?,
    public val resetAtMs: Long?,
    public val nowMs: Long,
    public val inThePlayer: Boolean = false,
    public val fromBefore: Boolean = false,
    public val beforeItWasSentAgain: Boolean = false,
    public val untold: Boolean = false,
)

public sealed interface PlaceVerdict {
    public val because: String

    public data class Take(override val because: String) : PlaceVerdict
    public data class Keep(override val because: String) : PlaceVerdict
    public data class Wait(override val because: String) : PlaceVerdict
    public data class Same(override val because: String) : PlaceVerdict
}

public object DevicePlaceRule {

    public fun decide(q: PlaceQuestion): PlaceVerdict {
        val moved = q.beforeItWasSentAgain || !samePlace(q.phone.state, q.sentWith ?: PlayState.Unplayed)
        val phoneAtMs = listOfNotNull(q.phone.savedAtMs.takeIf { moved }, q.resetAtMs).maxOrNull()
        return when {
            samePlace(q.phone.state, q.device) -> PlaceVerdict.Same("both are at the same place")
            q.inThePlayer -> PlaceVerdict.Wait("the phone has it in its player")
            q.fromBefore -> PlaceVerdict.Keep("the device was there before this phone first asked")
            q.startedOver() -> PlaceVerdict.Keep("the device was not told the phone's place, and is not there yet")
            !moved && q.resetAtMs == null -> PlaceVerdict.Take("only the device moved since it was sent")
            q.deviceAtMs == null -> PlaceVerdict.Keep("both moved, and the Pi's clock does not say when")
            phoneAtMs == null || phoneAtMs > q.nowMs ->
                PlaceVerdict.Keep("both moved, and the phone's clock does not say when")
            q.deviceAtMs > phoneAtMs -> PlaceVerdict.Take("both moved, the device last")
            else -> PlaceVerdict.Keep("both moved, the phone last")
        }
    }

    public fun samePlace(a: PlayState, b: PlayState): Boolean = when (a) {
        PlayState.Unplayed -> b == PlayState.Unplayed
        PlayState.Played -> b == PlayState.Played
        is PlayState.InProgress -> b is PlayState.InProgress && abs(a.positionMs - b.positionMs) < CLOSE_ENOUGH_MS
    }

    private fun PlaceQuestion.startedOver(): Boolean {
        val here = (phone.state as? PlayState.InProgress)?.positionMs ?: return false
        val there = (device as? PlayState.InProgress)?.positionMs ?: return false
        return untold && there < here
    }

    private const val CLOSE_ENOUGH_MS = 5_000L
}

private const val OLDEST_BELIEVED_MS = 31L * 24 * 60 * 60 * 1000
