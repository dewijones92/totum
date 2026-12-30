package com.dewijones92.totum.ui.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.common.Diag
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.domain.sending.leavesTheBoostOut
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.VolumeBoost

/** A player of the Pi has a boost of its own; on a device of this phone, the setting is this phone's. */
@Composable
private fun notHeardThere(): Int =
    if (LocalPlayerDestination.current == null) R.string.boost_not_heard_there else R.string.boost_not_heard_on_player

/** The device that gets the sound of [this] without the boost. */
@Composable
internal fun PlaybackState.boostNotHeardOn(): String? {
    if (volumeBoost == VolumeBoost.OFF || sending?.leavesTheBoostOut != true) return null
    return LocalPlayerDestination.current?.label ?: castDeviceName ?: stringResource(R.string.cast_strip_unnamed_device)
}

@Composable
internal fun PlaybackState.boostOnThisSong(): String? {
    val heardHere = LocalPlayerDestination.current == null && castDeviceName == null && !onCastDevice
    if (volumeBoost == VolumeBoost.OFF || contentKind != MediaContentKind.MUSIC || !heardHere) return null
    return if (songLufs != null) {
        stringResource(R.string.boost_one_level_for_the_song)
    } else {
        stringResource(R.string.boost_song_as_for_talk, stringResource(volumeBoost.labelRes()))
    }
}

@Composable
internal fun BoostTile(
    boost: VolumeBoost,
    onSetBoost: (VolumeBoost) -> Unit,
    modifier: Modifier = Modifier,
    notHeardOn: String? = null,
    onThisSong: String? = null,
) {
    LaunchedEffect(boost, notHeardOn) {
        if (notHeardOn != null) Diag.log("cast", "dewidebug boost ${boost.name}: $notHeardOn gets the sound without it")
    }
    PickerTile(
        icon = Icons.AutoMirrored.Outlined.VolumeUp,
        label = stringResource(R.string.volume_boost),
        shortLabel = stringResource(R.string.quick_boost),
        current = boost,
        options = VolumeBoost.entries,
        optionLabel = { stringResource(it.labelRes()) },
        onSelect = onSetBoost,
        active = boost != VolumeBoost.OFF && notHeardOn == null,
        modifier = modifier,
        note = notHeardOn?.let { stringResource(notHeardThere(), it, stringResource(boost.labelRes())) } ?: onThisSong,
    )
}
