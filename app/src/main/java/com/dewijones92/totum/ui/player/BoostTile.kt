package com.dewijones92.totum.ui.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.MediaContentKind
import com.dewijones92.totum.playback.PlaybackState
import com.dewijones92.totum.playback.VolumeBoost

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
    there: ChoiceThere? = null,
    onThisSong: String? = null,
) {
    LogWhatItSays("boost", boost.name, there)
    PickerTile(
        icon = Icons.AutoMirrored.Outlined.VolumeUp,
        label = stringResource(R.string.volume_boost),
        shortLabel = stringResource(R.string.quick_boost),
        current = boost,
        options = VolumeBoost.entries,
        optionLabel = { stringResource(it.labelRes()) },
        onSelect = onSetBoost,
        active = boost != VolumeBoost.OFF && there.counts,
        modifier = modifier,
        note = there?.words(stringResource(boost.labelRes())) ?: onThisSong,
    )
}
