package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.sending.Comes
import com.dewijones92.totum.domain.sending.NewChoice
import com.dewijones92.totum.domain.sending.leavesTheBoostOut
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.VolumeBoost

/** What stands between a choice and what [device] plays. */
internal sealed interface ChoiceThere {
    val device: String

    /** It gets the original sound. */
    data class LeftOut(override val device: String) : ChoiceThere

    data class NotYet(override val device: String, val comes: Comes) : ChoiceThere
}

/** Null when the boost that was chosen is what is heard. */
@Composable
internal fun PlaybackState.boostThere(): ChoiceThere? {
    val leftOut = volumeBoost != VolumeBoost.OFF && sending?.leavesTheBoostOut == true
    return if (leftOut) ChoiceThere.LeftOut(deviceThere()) else notYetThere(NewChoice::boost)
}

/** Null when silences are cut there, or not, as it is switched. */
@Composable
internal fun PlaybackState.silencesThere(): ChoiceThere? = notYetThere(NewChoice::silences)

/** Null when the captions that were chosen are the ones that are shown. */
@Composable
internal fun PlaybackState.captionsThere(): ChoiceThere? = notYetThere(NewChoice::captions)

@Composable
private fun PlaybackState.notYetThere(isAbout: (NewChoice) -> Boolean): ChoiceThere? =
    sending?.newChoice?.takeIf(isAbout)?.let { ChoiceThere.NotYet(deviceThere(), it.comes) }

@Composable
private fun PlaybackState.deviceThere(): String =
    LocalPlayerDestination.current?.label ?: castDeviceName ?: stringResource(R.string.cast_strip_unnamed_device)

@Composable
internal fun LogWhatItSays(button: String, setting: String, there: ChoiceThere?) = LaunchedEffect(setting, there) {
    if (there != null) Diag.log("cast", "dewidebug the $button button is on $setting and says $there")
}

/** A player of the Pi has a boost of its own; on a device of this phone, the setting is this phone's. */
@Composable
internal fun ChoiceThere.words(setting: String): String {
    val words = when (this) {
        is ChoiceThere.LeftOut ->
            if (LocalPlayerDestination.current == null) {
                R.string.boost_not_heard_there
            } else {
                R.string.boost_not_heard_on_player
            }
        is ChoiceThere.NotYet -> when (comes) {
            Comes.ON_ITS_WAY, Comes.UNKNOWN -> R.string.choice_on_its_way
            Comes.WHEN_IT_PLAYS_ON -> R.string.choice_when_it_plays_on
            Comes.WITH_THE_NEXT_ITEM -> R.string.choice_with_the_next_item
            Comes.NOT_TAKEN -> R.string.choice_not_taken
        }
    }
    return stringResource(words, device, setting)
}
