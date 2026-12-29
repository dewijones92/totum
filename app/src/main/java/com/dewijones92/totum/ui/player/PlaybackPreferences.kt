package com.dewijones92.totum.ui.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.PlaylistPlay
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.ChildCare
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.RepeatOne
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.domain.RepeatMode
import com.dewijones92.totum.domain.sending.Comes
import com.dewijones92.totum.domain.sending.NewSound
import com.dewijones92.totum.domain.sending.leavesTheBoostOut
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.VolumeBoost

/**
 * The offered playback rates, in one place — the below-artwork audio control and the
 * on-video overlay menu both read this, so they can't drift apart.
 *
 * Reaches 3x because a podcast at 3x is a real use (a slow talker), where a video rarely
 * is; one list serving both is simpler than two that mostly overlap.
 */
internal val PlaybackSpeeds: List<Float> = listOf(0.8f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f)

/** "1x", "1.5x" — trims the pointless ".0" a raw Float would show. */
internal fun speedLabel(speed: Float): String =
    if (speed == speed.toInt().toFloat()) "${speed.toInt()}x" else "${speed}x"

/**
 * The full player's playback preferences: rate, silence handling, auto-advance and
 * volume boost. Split out of the player itself because it had grown into a stack of
 * controls — and because these are the ones destined to move behind a single settings
 * affordance on the video (see docs/todos/ui-polish.md).
 */

// Both pillars now: silence is handled by raising the playback rate, which retimes
// audio and video together, so the old audio-only restriction is gone.
@Composable
internal fun SkipSilenceTile(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    there: SoundThere? = null,
) {
    LogWhatItSays("skip silences", if (checked) "on" else "off", there)
    ToggleTile(
        Icons.Outlined.GraphicEq,
        stringResource(R.string.skip_silence),
        checked,
        onChange,
        modifier,
        disabledReason = unavailableReason(PlayerFeature.SKIP_SILENCE),
        note = there?.words(onOrOff(checked)),
    )
}

@Composable
internal fun SingerTile(singer: SingerSwitch, modifier: Modifier = Modifier) {
    ToggleTile(Icons.Outlined.Mic, stringResource(R.string.karaoke_singer), singer.on, singer.onSet, modifier)
}

@Composable
internal fun AutoPlayNextTile(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    ToggleTile(
        Icons.AutoMirrored.Outlined.PlaylistPlay,
        stringResource(R.string.auto_play_next),
        checked,
        onChange,
        modifier,
        disabledReason = unavailableReason(PlayerFeature.AUTO_PLAY_NEXT),
    )
}

// Experimental, and labelled as such: a ~150ms start against 2-4s, but SABR is asked for a
// media time rather than a byte offset so it cannot seek yet.
@Composable
internal fun FastStartTile(checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    ToggleTile(
        Icons.Outlined.Bolt,
        stringResource(R.string.sabr_playback),
        checked,
        onChange,
        modifier,
        detail = stringResource(R.string.sabr_playback_detail),
        disabledReason = unavailableReason(PlayerFeature.FAST_START),
    )
}

@Composable
internal fun KidLockTile(onLock: () -> Unit, modifier: Modifier = Modifier) {
    ControlTile(
        icon = Icons.Outlined.ChildCare,
        label = stringResource(R.string.kid_lock),
        value = stringResource(R.string.kid_lock_hint),
        active = false,
        onClick = onLock,
        modifier = modifier,
    )
}

@Composable
internal fun SpeedControl(speed: Float, onSetSpeed: (Float) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            Icons.Outlined.Speed,
            // Described, like the boost icon beside it: the buttons say "1×, 1.5×, 2×" and without
            // this a screen reader gives no clue what they set.
            contentDescription = stringResource(R.string.playback_speed),
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PlaybackSpeeds.forEach { option ->
            TextButton(onClick = { onSetSpeed(option) }) {
                Text(
                    text = speedLabel(option),
                    color = if (option == speed) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/**
 * Lifts quiet audio. Levels rather than a slider: the useful range is small, and the
 * choice is remembered per source, so a quietly recorded podcast stays boosted without
 * shouting everywhere else.
 */
@Composable
internal fun BoostControl(boost: VolumeBoost, onSetBoost: (VolumeBoost) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Icon(
            Icons.AutoMirrored.Outlined.VolumeUp,
            // Described rather than null: the buttons beside it say "Off / Auto", so without this a
            // screen reader announces two settings of nothing. Found while writing the control
            // inventory, which could not name this control either.
            contentDescription = stringResource(R.string.volume_boost),
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VolumeBoost.entries.forEach { option ->
            TextButton(onClick = { onSetBoost(option) }) {
                Text(
                    text = stringResource(option.labelRes()),
                    color = if (option == boost) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

private fun VolumeBoost.labelRes(): Int = when (this) {
    VolumeBoost.OFF -> R.string.boost_off
    VolumeBoost.AUTO -> R.string.boost_auto
    VolumeBoost.EVEN_OUT -> R.string.boost_even_out
}

@Composable
internal fun SpeedTile(speed: Float, onSetSpeed: (Float) -> Unit, modifier: Modifier = Modifier) {
    PickerTile(
        icon = Icons.Outlined.Speed,
        label = stringResource(R.string.playback_speed),
        shortLabel = stringResource(R.string.quick_speed),
        current = speed,
        options = PlaybackSpeeds,
        optionLabel = { speedLabel(it) },
        onSelect = onSetSpeed,
        active = speed != 1f,
        modifier = modifier,
        disabledReason = unavailableReason(PlayerFeature.SPEED),
    )
}

/** What stands between a choice for the sound and what [device] plays. */
internal sealed interface SoundThere {
    val device: String

    /** It gets the original sound. */
    data class LeftOut(override val device: String) : SoundThere

    data class NotYet(override val device: String, val comes: Comes) : SoundThere
}

/** Null when the boost that was chosen is what is heard. */
@Composable
internal fun PlaybackState.boostThere(): SoundThere? {
    val leftOut = volumeBoost != VolumeBoost.OFF && sending?.leavesTheBoostOut == true
    return if (leftOut) SoundThere.LeftOut(deviceThere()) else notYetThere(NewSound::boost)
}

/** Null when silences are cut there, or not, as it is switched. */
@Composable
internal fun PlaybackState.silencesThere(): SoundThere? = notYetThere(NewSound::silences)

@Composable
private fun PlaybackState.notYetThere(isAbout: (NewSound) -> Boolean): SoundThere? =
    sending?.newSound?.takeIf(isAbout)?.let { SoundThere.NotYet(deviceThere(), it.comes) }

@Composable
private fun PlaybackState.deviceThere(): String =
    LocalPlayerDestination.current?.label ?: castDeviceName ?: stringResource(R.string.cast_strip_unnamed_device)

@Composable
private fun LogWhatItSays(button: String, setting: String, there: SoundThere?) = LaunchedEffect(setting, there) {
    if (there != null) Diag.log("cast", "dewidebug the $button button is on $setting and says $there")
}

/** A player of the Pi has a boost of its own; on a device of this phone, the setting is this phone's. */
@Composable
private fun SoundThere.words(setting: String): String {
    val words = when (this) {
        is SoundThere.LeftOut ->
            if (LocalPlayerDestination.current == null) {
                R.string.boost_not_heard_there
            } else {
                R.string.boost_not_heard_on_player
            }
        is SoundThere.NotYet -> when (comes) {
            Comes.ON_ITS_WAY, Comes.UNKNOWN -> R.string.sound_on_its_way
            Comes.WHEN_IT_PLAYS_ON -> R.string.sound_when_it_plays_on
            Comes.WITH_THE_NEXT_ITEM -> R.string.sound_with_the_next_item
            Comes.NOT_TAKEN -> R.string.sound_not_taken
        }
    }
    return stringResource(words, device, setting)
}

@Composable
internal fun BoostTile(
    boost: VolumeBoost,
    onSetBoost: (VolumeBoost) -> Unit,
    modifier: Modifier = Modifier,
    there: SoundThere? = null,
) {
    LogWhatItSays("boost", boost.name, there)
    val isOnItsWay = (there as? SoundThere.NotYet)?.comes == Comes.ON_ITS_WAY
    PickerTile(
        icon = Icons.AutoMirrored.Outlined.VolumeUp,
        label = stringResource(R.string.volume_boost),
        shortLabel = stringResource(R.string.quick_boost),
        current = boost,
        options = VolumeBoost.entries,
        optionLabel = { stringResource(it.labelRes()) },
        onSelect = onSetBoost,
        active = boost != VolumeBoost.OFF && (there == null || isOnItsWay),
        modifier = modifier,
        note = there?.words(stringResource(boost.labelRes())),
    )
}

@Composable
internal fun RepeatTile(
    mode: RepeatMode,
    onSetMode: (RepeatMode) -> Unit,
    modifier: Modifier = Modifier,
    options: List<RepeatMode> = RepeatMode.entries,
) {
    PickerTile(
        icon = if (mode == RepeatMode.ONE) Icons.Outlined.RepeatOne else Icons.Outlined.Repeat,
        label = stringResource(R.string.repeat),
        current = mode,
        options = options,
        optionLabel = { stringResource(it.labelRes()) },
        onSelect = { chosen ->
            Diag.log("advance", "repeat set to $chosen (was $mode)")
            onSetMode(chosen)
        },
        active = mode != RepeatMode.OFF,
        modifier = modifier,
    )
}

private fun RepeatMode.labelRes(): Int = when (this) {
    RepeatMode.OFF -> R.string.repeat_off
    RepeatMode.QUEUE -> R.string.repeat_queue
    RepeatMode.QUEUE_SHUFFLED -> R.string.repeat_queue_shuffled
    RepeatMode.GROUP -> R.string.repeat_group
    RepeatMode.GROUP_SHUFFLED -> R.string.repeat_group_shuffled
    RepeatMode.ONE -> R.string.repeat_one
}
