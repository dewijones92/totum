package com.dewijones92.totum.ui.common

import android.content.Context
import com.dewijones92.totum.R
import com.dewijones92.totum.playback.PlaysOn

internal fun Context.modeWords(listen: Boolean, on: PlaysOn?): String = when {
    on?.showsPictures == true -> getString(if (listen) R.string.listen_there else R.string.watch_there, on.device)
    listen -> getString(R.string.mode_audio_on)
    on != null -> getString(R.string.watch_without_a_screen, on.device)
    else -> getString(R.string.mode_video_on)
}
