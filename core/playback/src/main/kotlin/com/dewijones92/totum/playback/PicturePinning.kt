package com.dewijones92.totum.playback

import androidx.media3.common.TrackSelectionParameters
import com.dewijones92.totum.domain.PictureRung

internal data class VideoConstraints(val minHeight: Int, val maxHeight: Int, val maxFps: Int) {
    val text: String
        get() = "height ${if (minHeight == maxHeight) "$maxHeight" else "$minHeight..$maxHeight"}, " +
            "frame rate ${if (maxFps == Int.MAX_VALUE) "any" else "up to $maxFps"}"
}

internal object PicturePinning {

    fun encode(pin: PictureRung?): String? = pin?.let { "${it.height},${it.fps ?: 0}" }

    fun decode(text: String?): PictureRung? {
        val parts = text?.split(',') ?: return null
        if (parts.size != 2) return null
        val height = parts[0].toIntOrNull()?.takeIf { it > 0 } ?: return null
        val fps = parts[1].toIntOrNull()?.takeIf { it > 0 }
        return PictureRung(height, fps)
    }

    fun constraintsFor(pin: PictureRung?): VideoConstraints? = pin?.let {
        VideoConstraints(minHeight = it.height, maxHeight = it.height, maxFps = it.fps ?: Int.MAX_VALUE)
    }

    fun applyTo(builder: TrackSelectionParameters.Builder, pin: PictureRung?): TrackSelectionParameters.Builder {
        val constraints = constraintsFor(pin)
        if (constraints == null) {
            return builder.clearVideoSizeConstraints().setMaxVideoFrameRate(Int.MAX_VALUE)
        }
        return builder
            .setMinVideoSize(0, constraints.minHeight)
            .setMaxVideoSize(Int.MAX_VALUE, constraints.maxHeight)
            .setMaxVideoFrameRate(constraints.maxFps)
    }

    fun describe(pin: PictureRung?): String = constraintsFor(pin)?.let { "${pin?.text} pinned: ${it.text}" }
        ?: "no pin: the player's own track choice is unconstrained"
}
