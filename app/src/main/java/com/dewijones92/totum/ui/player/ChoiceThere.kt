package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.data.targets.Unavailable
import com.dewijones92.totum.data.targets.unavailable
import com.dewijones92.totum.domain.sending.Comes
import com.dewijones92.totum.domain.sending.NewChoice
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.VolumeBoost

/** What stands between a choice and what [device] plays. */
internal sealed interface ChoiceThere {
    val device: String

    data class LeftOut(override val device: String, val why: Unavailable) : ChoiceThere

    data class NotYet(override val device: String, val comes: Comes) : ChoiceThere
}

/** A control is lit where its choice counts, and that is so for all of them. A new choice may light up right away. */
internal val ChoiceThere?.counts: Boolean
    get() = this == null || this is ChoiceThere.NotYet && (comes == Comes.ON_ITS_WAY || comes == Comes.UNKNOWN)

/** Null when the boost that was chosen is what is heard. */
@Composable
internal fun PlaybackState.boostThere(): ChoiceThere? =
    there(PlayerFeature.BOOST, volumeBoost != VolumeBoost.OFF, NewChoice::boost)

/** Null when silences are cut there, or not, as it is switched. */
@Composable
internal fun PlaybackState.silencesThere(): ChoiceThere? =
    there(PlayerFeature.SKIP_SILENCE, skipSilence, NewChoice::silences)

/** Null when the captions that were chosen are the ones that are shown. */
@Composable
internal fun PlaybackState.captionsThere(): ChoiceThere? =
    there(PlayerFeature.CAPTIONS, subtitleLanguage != null, NewChoice::captions)

/** Null when it plays at the speed that was chosen. A new speed is never waited for. */
@Composable
internal fun PlaybackState.speedThere(): ChoiceThere? = there(PlayerFeature.SPEED, speed != 1f) { false }

/** For all but the boost, a player of the Pi says by itself what it cannot do ([LocalUnavailable]). */
@Composable
private fun PlaybackState.there(
    feature: PlayerFeature,
    isChosen: Boolean,
    isAbout: (NewChoice) -> Boolean,
): ChoiceThere? {
    val sending = sending ?: return null
    val asksTheSending = isChosen && (feature == PlayerFeature.BOOST || LocalPlayerDestination.current == null)
    val leftOut = if (asksTheSending) sending.unavailable(feature, speed) else null
    return when {
        leftOut != null -> ChoiceThere.LeftOut(deviceThere(), leftOut)
        else -> sending.newChoice?.takeIf(isAbout)?.let { ChoiceThere.NotYet(deviceThere(), it.comes) }
    }
}

@Composable
private fun PlaybackState.deviceThere(): String =
    LocalPlayerDestination.current?.label ?: castDeviceName ?: stringResource(R.string.cast_strip_unnamed_device)

@Composable
internal fun LogWhatItSays(button: String, setting: String, there: ChoiceThere?) = LaunchedEffect(setting, there) {
    if (there != null) Diag.log("cast", "dewidebug the $button button is on $setting and says $there")
}

/** A player of the Pi has settings of its own; on a device of this phone, the setting is this phone's. */
@Composable
internal fun ChoiceThere.words(setting: String): String = when (this) {
    is ChoiceThere.LeftOut -> stringResource(
        when (LocalPlayerDestination.current) {
            null -> R.string.choice_left_out_there
            else -> R.string.choice_left_out_on_player
        },
        stringResource(why.wording(), device),
        setting,
    )
    is ChoiceThere.NotYet -> stringResource(
        when (comes) {
            Comes.ON_ITS_WAY, Comes.UNKNOWN -> R.string.choice_on_its_way
            Comes.WHEN_IT_PLAYS_ON -> R.string.choice_when_it_plays_on
            Comes.WITH_THE_NEXT_ITEM -> R.string.choice_with_the_next_item
            Comes.NOT_TAKEN -> R.string.choice_not_taken
        },
        device,
        setting,
    )
}
