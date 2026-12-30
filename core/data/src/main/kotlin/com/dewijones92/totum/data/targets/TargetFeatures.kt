package com.dewijones92.totum.data.targets

import com.dewijones92.totum.domain.skipsSilence

public enum class PlayerFeature {
    SPEED,
    SKIP_SILENCE,
    BOOST,
    CAPTIONS,
    SECOND_CAPTIONS,
    QUALITY,
    SOUND_TRACK,
    LISTEN_OR_WATCH,
    NO_GAP,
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

    /** Music, an audiobook and a live stream each have rules of their own. */
    NOT_FOR_THIS_KIND,
    PLAYS_ONE_AFTER_THE_OTHER,
    PHONE_ONLY_SETTING,
    LOADS_ON_THIS_PHONE_ONLY,
}

/** What a device gives of a feature. What is not known is said to be so, and never passes for one of the others. */
public sealed interface WhatIsGiven {
    public data object Given : WhatIsGiven

    public data class LeftOut(val why: Unavailable) : WhatIsGiven

    public data object NotKnown : WhatIsGiven
}

/** What was chosen, and whose settings those are: this phone's, or those of a player of the Pi. */
public data class Asked(val speed: Float, val ofThePi: Boolean)

public val WhatIsGiven.whyNot: Unavailable? get() = (this as? WhatIsGiven.LeftOut)?.why

internal fun leftOut(why: Unavailable) = WhatIsGiven.LeftOut(why)

private fun givenUnless(why: Unavailable, isLeftOut: Boolean) = if (isLeftOut) leftOut(why) else WhatIsGiven.Given

/** What a player of the Pi can do with what plays there, whatever is chosen. */
public fun TargetState.gives(feature: PlayerFeature): WhatIsGiven = when (feature) {
    PlayerFeature.SPEED, PlayerFeature.SECOND_CAPTIONS -> leftOut(Unavailable.NOT_OFFERED_BY_DEVICE)
    PlayerFeature.SKIP_SILENCE -> when {
        playsByItself -> leftOut(Unavailable.NOT_OFFERED_BY_DEVICE)
        !offersSkipSilence -> leftOut(Unavailable.PLAYS_THE_PICTURE)
        else -> givenUnless(Unavailable.NOT_FOR_THIS_KIND, isLeftOut = !cutsSilencesOfThisKind)
    }
    PlayerFeature.BOOST, PlayerFeature.LISTEN_OR_WATCH ->
        givenUnless(Unavailable.NOT_OFFERED_BY_DEVICE, isLeftOut = playsByItself)
    PlayerFeature.NO_GAP -> leftOut(Unavailable.PLAYS_ONE_AFTER_THE_OTHER)
    PlayerFeature.CAPTIONS, PlayerFeature.QUALITY, PlayerFeature.SOUND_TRACK -> WhatIsGiven.NotKnown
    PlayerFeature.AUTO_PLAY_NEXT, PlayerFeature.FAST_START, PlayerFeature.EXPLORE ->
        leftOut(Unavailable.PHONE_ONLY_SETTING)
    PlayerFeature.RELATED, PlayerFeature.COMMENTS -> leftOut(Unavailable.LOADS_ON_THIS_PHONE_ONLY)
}

/** The Jellyfin app on it does. It is told what to play and from where, and nothing about the sound or the picture. */
private val TargetState.playsByItself: Boolean get() = plays == TargetPlays.JELLYFIN_ONLY

private val TargetState.cutsSilencesOfThisKind: Boolean
    get() = current?.toQueueEntry()?.item?.item?.contentKind?.skipsSilence(true) != false

public fun TargetState.unavailableFeatures(): Map<PlayerFeature, Unavailable> =
    PlayerFeature.entries.mapNotNull { feature -> gives(feature).whyNot?.let { feature to it } }.toMap()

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
