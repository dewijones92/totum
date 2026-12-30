package com.dewijones92.totum.ui.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.playback.VolumeBoost

@Composable
internal fun BoostTile(
    boost: VolumeBoost,
    onSetBoost: (VolumeBoost) -> Unit,
    there: ChoiceThere?,
    modifier: Modifier = Modifier,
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
        disabledReason = unavailableReason(PlayerFeature.BOOST),
        note = there?.words(stringResource(boost.labelRes())),
    )
}
