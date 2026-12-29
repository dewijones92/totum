package com.dewijones92.totum.ui.player

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.domain.sending.Comes
import com.dewijones92.totum.playback.VolumeBoost

@Composable
internal fun BoostTile(
    boost: VolumeBoost,
    onSetBoost: (VolumeBoost) -> Unit,
    modifier: Modifier = Modifier,
    there: ChoiceThere? = null,
) {
    LogWhatItSays("boost", boost.name, there)
    val isOnItsWay = (there as? ChoiceThere.NotYet)?.comes == Comes.ON_ITS_WAY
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
