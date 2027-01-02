package com.dewijones92.totum.data.targets

import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.isMadeReady
import com.dewijones92.totum.domain.sending.showsCaptions
import com.dewijones92.totum.domain.sending.speeds

public enum class PlayerFeature {
    SPEED,
    SKIP_SILENCE,
    BOOST,
    CAPTIONS,
    AUTO_PLAY_NEXT,
    FAST_START,
    EXPLORE,
    RELATED,
    COMMENTS,
}

public enum class Unavailable {
    NOT_OFFERED_BY_DEVICE,
    PLAYS_THE_PICTURE,

    /** The file or the stream goes as it is, so nothing of ours is worked into its sound. */
    GETS_THE_ORIGINAL,
    MADE_AT_HOME,

    /** There is no picture there that captions could be shown on. */
    PLAYS_ONLY_THE_SOUND,

    /** This way of sending the item has no place for them. */
    CAPTIONS_ARE_NOT_SENT,
    NOT_THAT_SPEED,
    PHONE_ONLY_SETTING,
    LOADS_ON_THIS_PHONE_ONLY,
}

public fun TargetState.unavailable(feature: PlayerFeature): Unavailable? = when (feature) {
    PlayerFeature.SPEED -> Unavailable.NOT_OFFERED_BY_DEVICE
    PlayerFeature.SKIP_SILENCE -> when {
        target.kind == TargetKind.OWN_DEVICE -> Unavailable.NOT_OFFERED_BY_DEVICE
        else -> Unavailable.PLAYS_THE_PICTURE.takeUnless { offersSkipSilence }
    }
    PlayerFeature.BOOST, PlayerFeature.CAPTIONS -> null
    PlayerFeature.AUTO_PLAY_NEXT, PlayerFeature.FAST_START, PlayerFeature.EXPLORE -> Unavailable.PHONE_ONLY_SETTING
    PlayerFeature.RELATED, PlayerFeature.COMMENTS -> Unavailable.LOADS_ON_THIS_PHONE_ONLY
}

/**
 * Why the device does not get [feature] with this item, by the facts of its sending. Null when it does, or when that is
 * not known. [speed] is the one that was chosen, and [isTheChosenCaption] says whether captions in
 * this language are the chosen ones.
 */
public fun Sending.unavailable(
    feature: PlayerFeature,
    speed: Float = 1f,
    isTheChosenCaption: (language: String?) -> Boolean = { true },
): Unavailable? = when (feature) {
    PlayerFeature.SPEED -> when (to.way.speeds?.contains(speed)) {
        null -> Unavailable.NOT_OFFERED_BY_DEVICE
        false -> Unavailable.NOT_THAT_SPEED
        true -> null
    }
    PlayerFeature.SKIP_SILENCE -> when {
        picture is Part.Sent -> Unavailable.PLAYS_THE_PICTURE
        (sound as? Part.Sent)?.made == Made.AsItIs -> Unavailable.GETS_THE_ORIGINAL
        from == ComesFrom.PI -> Unavailable.MADE_AT_HOME
        else -> null
    }
    PlayerFeature.BOOST -> Unavailable.GETS_THE_ORIGINAL.takeIf { without.any { it.extra == Extra.BOOST } }
    PlayerFeature.CAPTIONS -> captionsUnavailable(isTheChosenCaption)
    PlayerFeature.AUTO_PLAY_NEXT, PlayerFeature.FAST_START, PlayerFeature.EXPLORE,
    PlayerFeature.RELATED, PlayerFeature.COMMENTS,
    -> null
}

/** They are there only when the sending says so. Whoever left them out need not have said it. */
private fun Sending.captionsUnavailable(isTheChosen: (language: String?) -> Boolean): Unavailable? = when {
    !to.way.showsCaptions -> Unavailable.NOT_OFFERED_BY_DEVICE
    picture is Part.LeftOut || picture is Part.NotThere -> Unavailable.PLAYS_ONLY_THE_SOUND
    !isMadeReady || hasAllCaptions -> null
    else -> Unavailable.CAPTIONS_ARE_NOT_SENT.takeUnless { captions?.let { isTheChosen(it.language) } == true }
}

/** Over AirPlay they can only lie in the list that the device gets, and not every one reads them there. */
public val Sending.mayNotShowCaptions: Boolean
    get() = to.way == SendWay.AIRPLAY && captions?.fetched == false

public val Sending.soundIsMadeIntoStereo: Boolean
    get() = (sound as? Part.Sent)?.let { it.made is Made.Converted && it.what.channels == 2 } == true

public fun TargetState.unavailableFeatures(): Map<PlayerFeature, Unavailable> =
    PlayerFeature.entries.mapNotNull { feature -> unavailable(feature)?.let { feature to it } }.toMap()

public enum class VolumeWording { HARDWARE, SOFTWARE, PERCENT_ONLY }

public val TargetState.volumeWording: VolumeWording
    get() = when (volumeMode) {
        VolumeMode.HARDWARE -> VolumeWording.HARDWARE
        VolumeMode.SOFTWARE -> VolumeWording.SOFTWARE
        null -> VolumeWording.PERCENT_ONLY
    }

public sealed interface DockPlayer {
    public data class Remote(val state: TargetState) : DockPlayer

    public data object Phone : DockPlayer
}

public fun List<TargetState>.dockPlayerFor(selected: String?): DockPlayer =
    barFor(selected)?.let { DockPlayer.Remote(it) } ?: DockPlayer.Phone
