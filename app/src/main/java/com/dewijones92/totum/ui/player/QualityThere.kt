package com.dewijones92.totum.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.dewijones92.totum.R
import com.dewijones92.totum.data.targets.PlayerFeature
import com.dewijones92.totum.domain.sending.Part
import com.dewijones92.totum.playback.PlaybackState

/** The picture that a device plays, and the most that was asked for it. [height] is null until it is known. */
internal data class QualityThere(val height: Int?, val atMost: Int?, val leftOut: ChoiceThere?) {
    val isLit: Boolean get() = atMost != null && leftOut == null && (height ?: atMost) <= atMost
}

/** Null on this phone, where the quality that was picked is the one that plays. */
@Composable
internal fun PlaybackState.qualityThere(quality: QualityControl): QualityThere? {
    val sending = sending ?: return null
    val picture = sending.picture as? Part.Sent
    return QualityThere(
        height = picture?.let { it.heightNow ?: it.what.height },
        atMost = quality.atMostThere,
        leftOut = there(PlayerFeature.QUALITY, isChosen = quality.atMostThere != null) { false },
    )
}

@Composable
internal fun QualityThere.words(): String {
    val most = atMost?.let { stringResource(R.string.quality_at_most, it) }
    return when {
        most != null && leftOut != null -> leftOut.words(most)
        atMost != null && height != null && height != atMost ->
            stringResource(R.string.quality_at_most_and_plays, atMost, height)
        most != null -> most
        height != null -> stringResource(R.string.quality_plays, height)
        else -> stringResource(R.string.quality_best_there)
    }
}
