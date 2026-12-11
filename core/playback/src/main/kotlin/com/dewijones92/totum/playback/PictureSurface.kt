package com.dewijones92.totum.playback

import androidx.media3.common.util.UnstableApi

internal class PictureSurface(val widthPx: Int, val heightPx: Int) {

    val attached: Boolean get() = !(widthPx == 0 && heightPx == 0)

    val text: String
        get() = when {
            !attached -> "none (size 0x0: cleared, the page is not open or the app is in the background)"
            widthPx > 0 && heightPx > 0 -> "attached ${widthPx}x$heightPx"
            else -> "attached, size not reported"
        }

    companion object {
        @UnstableApi
        fun of(player: androidx.media3.common.Player): PictureSurface =
            player.surfaceSize.let { PictureSurface(it.width, it.height) }
    }
}
