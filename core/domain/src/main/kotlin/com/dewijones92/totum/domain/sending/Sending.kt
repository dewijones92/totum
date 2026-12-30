package com.dewijones92.totum.domain.sending

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What Totum knows about sending one item to one device: the one model behind the card "What is happening", the log
 * and a report. Facts only, told by the code that decides; the words for people are the app's.
 *
 * [saidAtMs] is the sender's clock when it said this. The times in here are by that clock, not by the reader's.
 */
@Serializable
public data class Sending(
    /** Null while the device is only being connected to. */
    val itemId: String? = null,
    val to: Receiver,
    val steps: List<Step> = emptyList(),
    val picture: Part = Part.Unknown,
    val sound: Part = Part.Unknown,
    val from: ComesFrom = ComesFrom.UNKNOWN,
    val fetched: Fetched? = null,
    val tried: List<Tried> = emptyList(),
    val without: List<Without> = emptyList(),
    /** The ones that are switched on, when the device was given them. */
    val captions: Captions? = null,
    /** The device has all of them, and is told while it plays which one to show. */
    val hasAllCaptions: Boolean = false,
    val startedAtMs: Long = 0,
    val playedAfterMs: Long? = null,
    val saidAtMs: Long = 0,
    /** What may be chosen for the sound of the film, for this device from now on. Null when there is no choice. */
    val soundOffer: SoundOffer? = null,
    /** Chosen while it plays, and not heard on the device yet. */
    val newChoice: NewChoice? = null,
)

/** From here on the way it goes is settled, and with it what goes along. */
public val Sending.isMadeReady: Boolean
    get() = when (steps.find { it.kind == StepKind.MADE_READY }?.state) {
        is StepState.Done, StepState.NotNeeded, is StepState.CannotSee -> true
        else -> false
    }

/** Says of each choice whether it is among the changed ones. */
@Serializable
public data class NewChoice(
    val comes: Comes = Comes.UNKNOWN,
    val boost: Boolean = false,
    val silences: Boolean = false,
    val captions: Boolean = false,
)

@Serializable
public enum class Comes {
    ON_ITS_WAY,

    /** Nothing is sent to a device that is paused. */
    WHEN_IT_PLAYS_ON,
    WITH_THE_NEXT_ITEM,

    /** It was sent, and the device did not take it in time. */
    NOT_TAKEN,
    UNKNOWN,
}

@Serializable
public enum class SoundOffer { SEND_THE_ORIGINAL, CONVERT_IT }

@Serializable
public data class Receiver(
    val name: String,
    val way: SendWay = SendWay.UNKNOWN,
    val model: String? = null,
    val plays: Plays = Plays.Unknown,
)

@Serializable
public enum class SendWay { CHROMECAST, DLNA, AIRPLAY, KODI, TOTUM_TV, BROWSER, JELLYFIN, SPEAKER, UNKNOWN }

/** What the device can play, and how Totum knows. */
@Serializable
public sealed interface Plays {

    @Serializable
    @SerialName("said")
    public data class SaidByIt(val shapes: List<Shape>) : Plays

    @Serializable
    @SerialName("model")
    public data class KnownForTheModel(val model: String, val shapes: List<Shape>) : Plays

    @Serializable
    @SerialName("guess")
    public data class Guessed(val shapes: List<Shape>) : Plays

    @Serializable
    @SerialName("unknown")
    public data object Unknown : Plays
}

/** A kind of picture or sound. What is null is not known. */
@Serializable
public data class Shape(
    val codec: String? = null,
    val container: String? = null,
    val height: Int? = null,
    val channels: Int? = null,
)

@Serializable
public enum class ComesFrom { PHONE, PI, INTERNET, UNKNOWN }

@Serializable
public data class Fetched(val bytes: Long, val bitsPerSecond: Long? = null)

/** The picture or the sound of the item. */
@Serializable
public sealed interface Part {

    /** [heightNow] is what the device fetches now, when that is lower than the best it was offered. */
    @Serializable
    @SerialName("sent")
    public data class Sent(val what: Shape, val made: Made = Made.Unknown, val heightNow: Int? = null) : Part

    /** [what] is the picture or sound that the item has and the device does not get. */
    @Serializable
    @SerialName("left-out")
    public data class LeftOut(val why: Why, val what: Shape? = null) : Part

    @Serializable
    @SerialName("not-there")
    public data object NotThere : Part

    @Serializable
    @SerialName("unknown")
    public data object Unknown : Part
}

/** What was done to a part before it was sent. */
@Serializable
public sealed interface Made {

    @Serializable
    @SerialName("as-it-is")
    public data object AsItIs : Made

    /** The same picture or sound in another wrapping. */
    @Serializable
    @SerialName("repackaged")
    public data class Repackaged(val from: String? = null, val to: String? = null) : Made

    @Serializable
    @SerialName("converted")
    public data class Converted(val from: Shape, val why: Why) : Made

    @Serializable
    @SerialName("unknown")
    public data object Unknown : Made
}

/** A way that was tried for this item and dropped. */
@Serializable
public data class Tried(
    val picture: Part = Part.Unknown,
    val sound: Part = Part.Unknown,
    val why: Why = Why(),
    val afterMs: Long? = null,
)

@Serializable
public data class Without(val extra: Extra = Extra.UNKNOWN, val why: Why = Why())

@Serializable
public enum class Extra { BOOST, SILENCE_SKIPPING, SPEED, SEGMENT_SKIPS, CAPTIONS, UNKNOWN }

/** They lie [beside] the film in a file of their own, or in its pieces. What was not [fetched] is not shown. */
@Serializable
public data class Captions(
    val language: String? = null,
    val beside: Boolean = false,
    val fetched: Boolean = false,
)

@Serializable
public data class Why(val reason: Reason = Reason.UNKNOWN, val said: Said? = null)

public fun Why(reason: Reason, said: String): Why = Why(reason, Said.by(said))

@Serializable
public enum class Reason {
    CANNOT_PLAY_THIS_FORMAT,
    CANNOT_PLAY_THIS_SIZE,

    /** A speaker, or a device that names no picture it can show. */
    PLAYS_SOUND_ONLY,
    THIS_WAY_CANNOT_CARRY_IT,
    CANNOT_BE_READ,
    FILE_IS_GONE,
    BOOST_IS_ON,
    SILENCE_SKIPPING_IS_ON,
    ONLY_SOUND_WAS_ASKED_FOR,
    ON_MOBILE_DATA,

    /** The picture was asked for and did not come, or it was given up on because it did not keep up. */
    PICTURE_COULD_NOT_BE_LOADED,
    ONLY_THE_SOUND_IS_SAVED,
    THE_ORIGINAL_IS_SENT,
    NOT_FOUND,
    DID_NOT_CONNECT,
    NO_ANSWER,
    REFUSED,
    DID_NOT_FETCH_IT,
    TOO_SLOW,
    LOST,
    NO_ADDRESS,
    VPN_IN_THE_WAY,
    SOURCE_NOT_REACHED,

    /** Its address is good for some hours only, and those are over. */
    ADDRESS_RAN_OUT,
    SOUND_CANNOT_BE_DECODED,

    /** It was fetched and then nothing played. */
    DID_NOT_START,
    STOPPED_WITH_AN_ERROR,

    NEARLY_EVERY_DEVICE_PLAYS_IT,

    /** Many devices take the film with this sound and then play it without a sound. */
    OFTEN_STAYS_SILENT,

    /** Many devices show black for this kind of picture, and say nothing. */
    OFTEN_STAYS_BLACK,
    CHOSEN_BY_YOU,
    EVERY_WAY_WAS_REFUSED,
    UNKNOWN,
}
