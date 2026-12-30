package com.dewijones92.totum.data.targets

import com.dewijones92.totum.data.targets.WhatIsGiven.Given
import com.dewijones92.totum.data.targets.WhatIsGiven.NotKnown
import com.dewijones92.totum.domain.sending.ComesFrom
import com.dewijones92.totum.domain.sending.Extra
import com.dewijones92.totum.domain.sending.Made
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.domain.sending.SendWay
import com.dewijones92.totum.domain.sending.Sending
import com.dewijones92.totum.domain.sending.showsCaptions
import com.dewijones92.totum.domain.sending.speeds

/** Whether the device gets [feature] with this item, by the facts of its sending. */
public fun Sending.gives(feature: PlayerFeature, asked: Asked): WhatIsGiven = when (feature) {
    PlayerFeature.SPEED -> speedGiven(asked)
    PlayerFeature.SKIP_SILENCE -> silencesGiven(asked)
    PlayerFeature.BOOST -> boostGiven()
    PlayerFeature.CAPTIONS -> captionsGiven()
    PlayerFeature.SECOND_CAPTIONS -> leftOut(Unavailable.NOT_OFFERED_BY_DEVICE)
    PlayerFeature.QUALITY -> qualityGiven()
    PlayerFeature.SOUND_TRACK -> givenWhenKnown(sound)
    PlayerFeature.NO_GAP -> withoutAGap()
    PlayerFeature.FAST_START -> leftOut(Unavailable.PHONE_ONLY_SETTING)
    PlayerFeature.LISTEN_OR_WATCH, PlayerFeature.AUTO_PLAY_NEXT, PlayerFeature.EXPLORE,
    PlayerFeature.RELATED, PlayerFeature.COMMENTS,
    -> Given
}

private fun givenWhenKnown(part: Part): WhatIsGiven = if (part == Part.Unknown) NotKnown else Given

private fun Sending.speedGiven(asked: Asked): WhatIsGiven {
    val speeds = to.way.speeds
    return when {
        to.way == SendWay.UNKNOWN -> NotKnown
        speeds == null -> leftOut(Unavailable.NOT_OFFERED_BY_DEVICE)
        asked.speed !in speeds -> leftOut(Unavailable.NOT_THAT_SPEED)
        else -> Given
    }
}

private fun Sending.silencesGiven(asked: Asked): WhatIsGiven = when {
    to.way == SendWay.JELLYFIN -> leftOut(Unavailable.NOT_OFFERED_BY_DEVICE)
    picture is Part.Sent -> leftOut(Unavailable.PLAYS_THE_PICTURE)
    (sound as? Part.Sent)?.made == Made.AsItIs -> leftOut(Unavailable.GETS_THE_ORIGINAL)
    from == ComesFrom.PI && !asked.ofThePi -> leftOut(Unavailable.MADE_AT_HOME)
    else -> givenWhenKnown(sound)
}

private fun Sending.boostGiven(): WhatIsGiven = when {
    to.way == SendWay.JELLYFIN -> leftOut(Unavailable.NOT_OFFERED_BY_DEVICE)
    without.any { it.extra == Extra.BOOST } -> leftOut(Unavailable.GETS_THE_ORIGINAL)
    else -> givenWhenKnown(sound)
}

private fun Sending.qualityGiven(): WhatIsGiven = when (picture) {
    Part.NotThere, is Part.LeftOut -> leftOut(Unavailable.PLAYS_ONLY_THE_SOUND)
    is Part.Sent, Part.Unknown -> givenWhenKnown(picture)
}

private fun Sending.withoutAGap(): WhatIsGiven = when (to.way) {
    SendWay.CHROMECAST -> Given
    SendWay.DLNA, SendWay.AIRPLAY, SendWay.KODI, SendWay.TOTUM_TV, SendWay.BROWSER, SendWay.JELLYFIN,
    SendWay.SPEAKER,
    -> leftOut(Unavailable.PLAYS_ONE_AFTER_THE_OTHER)
    SendWay.UNKNOWN -> NotKnown
}

private fun Sending.captionsGiven(): WhatIsGiven = when {
    !to.way.showsCaptions -> leftOut(Unavailable.NOT_OFFERED_BY_DEVICE)
    picture is Part.LeftOut -> leftOut(Unavailable.PLAYS_ONLY_THE_SOUND)
    without.any { it.extra == Extra.CAPTIONS } -> leftOut(Unavailable.CAPTIONS_ARE_NOT_SENT)
    captions != null -> Given
    else -> NotKnown
}

/** Over AirPlay they can only lie in the list that the device gets, and not every one reads them there. */
public val Sending.mayNotShowCaptions: Boolean
    get() = to.way == SendWay.AIRPLAY && captions?.fetched == false

public val Sending.soundIsMadeIntoStereo: Boolean
    get() = (sound as? Part.Sent)?.let { it.made is Made.Converted && it.what.channels == 2 } == true
