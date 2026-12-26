package com.dewijones92.totum.domain.sending

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
public data class Step(val kind: StepKind = StepKind.UNKNOWN, val state: StepState = StepState.Waiting)

/** In the order in which they happen. The first two belong to the device, the others to an item. */
@Serializable
public enum class StepKind {
    FOUND,
    CONNECTED,
    MADE_READY,
    ASKED_TO_PLAY,
    FETCHES_PICTURE,
    FETCHES_SOUND,
    PLAYING,
    UNKNOWN,
    ;

    public val ofTheDevice: Boolean get() = this == FOUND || this == CONNECTED

    public companion object {
        public val OF_THE_DEVICE: List<StepKind> = listOf(FOUND, CONNECTED)
        public val OF_AN_ITEM: List<StepKind> =
            listOf(MADE_READY, ASKED_TO_PLAY, FETCHES_PICTURE, FETCHES_SOUND, PLAYING)
    }
}

@Serializable
public sealed interface StepState {

    @Serializable
    @SerialName("waiting")
    public data object Waiting : StepState

    @Serializable
    @SerialName("going")
    public data class Going(val startedAtMs: Long, val percent: Int? = null) : StepState

    /** [tookMs] is null when only its end was seen. */
    @Serializable
    @SerialName("done")
    public data class Done(val tookMs: Long? = null) : StepState

    /** Said by a watch, after the time it allows. [usuallyMs] is null until enough of them were seen. */
    @Serializable
    @SerialName("hangs")
    public data class Hangs(val startedAtMs: Long, val usuallyMs: Long? = null) : StepState

    @Serializable
    @SerialName("failed")
    public data class Failed(val why: Why, val afterMs: Long? = null) : StepState

    @Serializable
    @SerialName("not-needed")
    public data object NotNeeded : StepState

    @Serializable
    @SerialName("cannot-see")
    public data class CannotSee(val why: Unseen = Unseen.UNKNOWN) : StepState

    @Serializable
    @SerialName("unknown")
    public data object Unknown : StepState
}

@Serializable
public enum class Unseen {
    /** The device fetches it from somewhere else, so nothing passes through Totum. */
    FETCHED_ELSEWHERE,
    THE_DEVICE_DOES_NOT_SAY,
    UNKNOWN,
}
