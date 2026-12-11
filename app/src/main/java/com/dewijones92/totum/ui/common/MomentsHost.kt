package com.dewijones92.totum.ui.common

import androidx.compose.runtime.staticCompositionLocalOf
import com.dewijones92.totum.data.moments.Moment
import com.dewijones92.totum.data.moments.Moments
import com.dewijones92.totum.domain.MediaItem

class MomentsHost(
    val moments: Moments,
    val save: () -> Unit,
    val play: (MediaItem, Moment) -> Unit,
)

internal val LocalMoments = staticCompositionLocalOf<MomentsHost?> { null }
